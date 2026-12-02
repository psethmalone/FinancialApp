package com.example.financehome.ui.travel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.TravelWeekBreakdown
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

private enum class TravelTab(val label: String, val icon: ImageVector) {
    PER_DIEM_BONUS("Per Diem & Bonus", Icons.Default.AttachMoney),
    REFUNDABLE("Refundable", Icons.Default.ReceiptLong),
    VAULT("Travel Vault", Icons.Default.FlightTakeoff)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelScreen(
    viewModel: TravelViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val config = uiState.travelPayConfig
    val summary = uiState.summary
    val weekBreakdowns = uiState.weekBreakdowns
    val refundableExpenses = uiState.refundableExpenses
    val infoSearchQuery = uiState.infoSearchQuery
    val selectedInfoType = uiState.selectedInfoType
    val filteredInfoRecords = uiState.filteredInfoRecords

    var activeTab by remember { mutableStateOf(TravelTab.PER_DIEM_BONUS) }
    var showEditRatesDialog by remember { mutableStateOf(false) }
    var editingWeek by remember { mutableStateOf<TravelWeekEntity?>(null) }
    var showNewWeekDialog by remember { mutableStateOf(false) }
    var showAddRefundableDialog by remember { mutableStateOf(false) }
    var reimbursingExpense by remember { mutableStateOf<RefundableExpenseEntity?>(null) }
    var refundableFilter by remember { mutableStateOf<String?>(null) }
    var editingInfoRecord by remember { mutableStateOf<TravelInfoRecordEntity?>(null) }
    var showNewInfoDialog by remember { mutableStateOf(false) }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Work Travel Hub", fontWeight = FontWeight.Bold)
                        Text(
                            "Per diem, editable weekly bonus, refunds & tickets",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showEditRatesDialog = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Edit Default Travel Rates")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    when (activeTab) {
                        TravelTab.PER_DIEM_BONUS -> {
                            editingWeek = null
                            showNewWeekDialog = true
                        }
                        TravelTab.REFUNDABLE -> showAddRefundableDialog = true
                        TravelTab.VAULT -> {
                            editingInfoRecord = null
                            showNewInfoDialog = true
                        }
                    }
                },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = {
                    Text(
                        when (activeTab) {
                            TravelTab.PER_DIEM_BONUS -> "Log Travel Week"
                            TravelTab.REFUNDABLE -> "Add Work Expense"
                            TravelTab.VAULT -> "Save Travel Info"
                        }
                    )
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top Travel Summary Strip
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ACTIVE EXTRA PAY",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "+${currencyFormat.format(summary.activeExtraIncomeTotal)}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = ColorIncome
                        )
                        Text(
                            text = "${summary.activeWeeksCount} wk • ${summary.activeDaysOutTotal} days out",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "PENDING REFUNDS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = currencyFormat.format(summary.pendingReimbursementTotal + summary.submittedReimbursementTotal),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (summary.pendingReimbursementTotal + summary.submittedReimbursementTotal > 0) ColorWarning else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Reimbursed: ${currencyFormat.format(summary.reimbursedTotal)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Tab switcher
            TabRow(selectedTabIndex = activeTab.ordinal) {
                TravelTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                            }
                        }
                    )
                }
            }

            when (activeTab) {
                TravelTab.PER_DIEM_BONUS -> {
                    PerDiemBonusTab(
                        config = config,
                        weekBreakdowns = weekBreakdowns,
                        currencyFormat = currencyFormat,
                        onEditRates = { showEditRatesDialog = true },
                        onToggleAutoInclude = { checked ->
                            viewModel.onEvent(
                                TravelUiEvent.UpdateDefaultConfig(
                                    config.dailyPerDiemRate,
                                    config.weeklyBonusRate,
                                    config.bonusMode,
                                    config.targetDaysForFullBonus,
                                    checked
                                )
                            )
                        },
                        onAdjustDays = { week, delta ->
                            viewModel.onEvent(TravelUiEvent.AdjustWeekDaysOut(week, delta))
                        },
                        onEditWeek = { week ->
                            editingWeek = week
                            showNewWeekDialog = true
                        },
                        onToggleIncluded = { week ->
                            viewModel.onEvent(TravelUiEvent.ToggleWeekIncludedInPaycheck(week))
                        },
                        onTogglePaidOut = { week ->
                            viewModel.onEvent(TravelUiEvent.ToggleWeekPaidOut(week))
                        },
                        onDeleteWeek = { week ->
                            viewModel.onEvent(TravelUiEvent.DeleteTravelWeek(week))
                        }
                    )
                }

                TravelTab.REFUNDABLE -> {
                    RefundableExpensesTab(
                        expenses = refundableExpenses,
                        selectedStatusFilter = refundableFilter,
                        onSelectStatusFilter = { refundableFilter = it },
                        currencyFormat = currencyFormat,
                        onMarkSubmitted = { expense ->
                            viewModel.onEvent(
                                TravelUiEvent.UpdateRefundableStatus(expense, RefundableStatus.SUBMITTED)
                            )
                        },
                        onMarkReimbursedClick = { expense ->
                            reimbursingExpense = expense
                        },
                        onDeleteExpense = { expense ->
                            viewModel.onEvent(TravelUiEvent.DeleteRefundableExpense(expense))
                        }
                    )
                }

                TravelTab.VAULT -> {
                    TravelInfoVaultTab(
                        records = filteredInfoRecords,
                        searchQuery = infoSearchQuery,
                        onSearchQueryChange = {
                            viewModel.onEvent(TravelUiEvent.UpdateInfoSearchQuery(it))
                        },
                        selectedType = selectedInfoType,
                        onSelectType = {
                            viewModel.onEvent(TravelUiEvent.SelectInfoType(it))
                        },
                        onCopy = { label, value ->
                            copyToClipboard(context, label, value)
                        },
                        onTogglePin = { rec ->
                            viewModel.onEvent(TravelUiEvent.ToggleTravelInfoPinned(rec))
                        },
                        onEditRecord = { rec ->
                            editingInfoRecord = rec
                            showNewInfoDialog = true
                        },
                        onDeleteRecord = { rec ->
                            viewModel.onEvent(TravelUiEvent.DeleteTravelInfo(rec))
                        }
                    )
                }
            }
        }
    }

    if (showEditRatesDialog) {
        TravelRatesConfigDialog(
            initial = config,
            onDismiss = { showEditRatesDialog = false },
            onSave = { perDiem, bonusRate, mode, targetDays, includeInCheck ->
                viewModel.onEvent(
                    TravelUiEvent.UpdateDefaultConfig(perDiem, bonusRate, mode, targetDays, includeInCheck)
                )
                showEditRatesDialog = false
            }
        )
    }

    if (showNewWeekDialog) {
        TravelWeekEditorDialog(
            initialWeek = editingWeek,
            defaultConfig = config,
            onDismiss = { showNewWeekDialog = false },
            onSave = { startDate, daysOut, perDiemRate, bonusRate, bonusMode, targetDays, bonusOverride, includeInCheck, isPaidOut, notes ->
                viewModel.onEvent(
                    TravelUiEvent.SaveTravelWeek(
                        id = editingWeek?.id,
                        weekStartDate = startDate,
                        daysOut = daysOut,
                        perDiemDailyRate = perDiemRate,
                        weeklyBonusRate = bonusRate,
                        bonusMode = bonusMode,
                        targetDaysForFullBonus = targetDays,
                        bonusOverrideAmount = bonusOverride,
                        isIncludedInPaycheck = includeInCheck,
                        isPaidOut = isPaidOut,
                        notes = notes
                    )
                )
                showNewWeekDialog = false
            }
        )
    }

    if (showAddRefundableDialog) {
        AddRefundableExpenseDialog(
            onDismiss = { showAddRefundableDialog = false },
            onSave = { merchant, amount, category, tripName, notes, logBankTx ->
                viewModel.onEvent(
                    TravelUiEvent.AddRefundableExpense(merchant, amount, category, tripName, notes, logBankTx)
                )
                showAddRefundableDialog = false
            }
        )
    }

    reimbursingExpense?.let { expense ->
        AlertDialog(
            onDismissRequest = { reimbursingExpense = null },
            title = { Text("Mark Expense Reimbursed") },
            text = {
                Text(
                    "Record ${currencyFormat.format(expense.amount)} from ${expense.merchant} as reimbursed? " +
                        "You can also post an incoming credit transaction so your Cash Buffer increases."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.onEvent(
                        TravelUiEvent.UpdateRefundableStatus(
                            expense,
                            RefundableStatus.REIMBURSED,
                            alsoLogReimbursementCredit = true
                        )
                    )
                    reimbursingExpense = null
                }) {
                    Text("Mark & Credit Bank")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        viewModel.onEvent(
                            TravelUiEvent.UpdateRefundableStatus(
                                expense,
                                RefundableStatus.REIMBURSED,
                                alsoLogReimbursementCredit = false
                            )
                        )
                        reimbursingExpense = null
                    }) {
                        Text("Status Only")
                    }
                    TextButton(onClick = { reimbursingExpense = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showNewInfoDialog) {
        TravelInfoEditorDialog(
            initial = editingInfoRecord,
            onDismiss = { showNewInfoDialog = false },
            onSave = { type, title, provider, conf, ticket, dateText, details, notes, isPinned ->
                viewModel.onEvent(
                    TravelUiEvent.SaveTravelInfoRecord(
                        id = editingInfoRecord?.id,
                        recordType = type,
                        title = title,
                        providerName = provider,
                        confirmationCode = conf,
                        ticketNumber = ticket,
                        travelDateText = dateText,
                        secondaryDetails = details,
                        notes = notes,
                        isPinned = isPinned
                    )
                )
                showNewInfoDialog = false
            }
        )
    }
}

@Composable
private fun PerDiemBonusTab(
    config: TravelPayConfig,
    weekBreakdowns: List<TravelWeekBreakdown>,
    currencyFormat: NumberFormat,
    onEditRates: () -> Unit,
    onToggleAutoInclude: (Boolean) -> Unit,
    onAdjustDays: (TravelWeekEntity, Int) -> Unit,
    onEditWeek: (TravelWeekEntity) -> Unit,
    onToggleIncluded: (TravelWeekEntity) -> Unit,
    onTogglePaidOut: (TravelWeekEntity) -> Unit,
    onDeleteWeek: (TravelWeekEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Default Travel Pay Rates", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${currencyFormat.format(config.dailyPerDiemRate)}/day per diem • " +
                                    "${currencyFormat.format(config.weeklyBonusRate)} (${config.bonusMode.shortLabel})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = onEditRates, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit Rates")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Include unpaid travel pay in Cash Flow & Safe-to-Spend",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Switch(
                            checked = config.includeActiveTravelIncomeInPaycheck,
                            onCheckedChange = onToggleAutoInclude
                        )
                    }
                }
            }
        }

        if (weekBreakdowns.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.WorkOutline, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No travel weeks logged yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Tap \"Log Travel Week\" to track days out, per diem, and your editable weekly bonus.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(weekBreakdowns, key = { it.week.id }) { item ->
                val week = item.week
                val mode = TravelBonusMode.fromString(week.bonusMode)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (week.isPaidOut) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(week.weekLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${currencyFormat.format(week.perDiemDailyRate)}/day • Bonus: ${mode.shortLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "+${currencyFormat.format(item.totalExtraIncome)}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = if (week.isPaidOut) MaterialTheme.colorScheme.outline else ColorIncome
                            )
                        }

                        // Days Out quick stepper
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Days Out This Week", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedIconButton(
                                    onClick = { onAdjustDays(week, -1) },
                                    enabled = week.daysOut > 0,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "Decrease days out", modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = "${item.clampedDaysOut} / 7 days",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                OutlinedIconButton(
                                    onClick = { onAdjustDays(week, 1) },
                                    enabled = week.daysOut < 7,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Increase days out", modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Breakdown row
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Per Diem", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                    Text(currencyFormat.format(item.perDiemTotal), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (week.bonusOverrideAmount != null) "Weekly Bonus (Custom)" else "Weekly Bonus",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (week.bonusOverrideAmount != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    )
                                    Text(currencyFormat.format(item.weeklyBonusTotal), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (!week.notes.isNullOrBlank()) {
                            Text(
                                text = week.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Action chips + edit button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = !week.isPaidOut && week.isIncludedInPaycheck,
                                onClick = { onToggleIncluded(week) },
                                label = { Text("In Paycheck") },
                                leadingIcon = if (!week.isPaidOut && week.isIncludedInPaycheck) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                } else null
                            )
                            FilterChip(
                                selected = week.isPaidOut,
                                onClick = { onTogglePaidOut(week) },
                                label = { Text(if (week.isPaidOut) "Paid Out" else "Mark Paid") }
                            )
                            OutlinedButton(
                                onClick = { onEditWeek(week) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit Bonus")
                            }
                            IconButton(onClick = { onDeleteWeek(week) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Travel Week", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RefundableExpensesTab(
    expenses: List<RefundableExpenseEntity>,
    selectedStatusFilter: String?,
    onSelectStatusFilter: (String?) -> Unit,
    currencyFormat: NumberFormat,
    onMarkSubmitted: (RefundableExpenseEntity) -> Unit,
    onMarkReimbursedClick: (RefundableExpenseEntity) -> Unit,
    onDeleteExpense: (RefundableExpenseEntity) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    val filtered = remember(expenses, selectedStatusFilter) {
        if (selectedStatusFilter == null) expenses else expenses.filter { it.status == selectedStatusFilter }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedStatusFilter == null,
                    onClick = { onSelectStatusFilter(null) },
                    label = { Text("All (${expenses.size})") }
                )
                FilterChip(
                    selected = selectedStatusFilter == RefundableStatus.PENDING,
                    onClick = { onSelectStatusFilter(RefundableStatus.PENDING) },
                    label = { Text("Pending (${expenses.count { it.status == RefundableStatus.PENDING }})") }
                )
                FilterChip(
                    selected = selectedStatusFilter == RefundableStatus.SUBMITTED,
                    onClick = { onSelectStatusFilter(RefundableStatus.SUBMITTED) },
                    label = { Text("Submitted (${expenses.count { it.status == RefundableStatus.SUBMITTED }})") }
                )
                FilterChip(
                    selected = selectedStatusFilter == RefundableStatus.REIMBURSED,
                    onClick = { onSelectStatusFilter(RefundableStatus.REIMBURSED) },
                    label = { Text("Reimbursed (${expenses.count { it.status == RefundableStatus.REIMBURSED }})") }
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Text("No refundable work expenses", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Add work trip charges here—or toggle \"Refundable Work Expense\" on any transaction—to track reimbursements without skewing Safe-to-Spend.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { expense ->
                val statusColor = when (expense.status) {
                    RefundableStatus.REIMBURSED -> ColorIncome
                    RefundableStatus.SUBMITTED -> MaterialTheme.colorScheme.primary
                    else -> ColorWarning
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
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
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(expense.merchant, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "${expense.tripName} • ${expense.category} • ${dateFormat.format(Date(expense.expenseDateMillis))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(currencyFormat.format(expense.amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = statusColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = expense.status,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (!expense.notes.isNullOrBlank()) {
                            Text(expense.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (expense.status == RefundableStatus.PENDING) {
                                OutlinedButton(
                                    onClick = { onMarkSubmitted(expense) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Mark Submitted")
                                }
                            }
                            if (expense.status != RefundableStatus.REIMBURSED) {
                                FilledTonalButton(
                                    onClick = { onMarkReimbursedClick(expense) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reimbursed")
                                }
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeleteExpense(expense) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Refundable Expense", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TravelInfoVaultTab(
    records: List<TravelInfoRecordEntity>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedType: TravelInfoType?,
    onSelectType: (TravelInfoType?) -> Unit,
    onCopy: (String, String) -> Unit,
    onTogglePin: (TravelInfoRecordEntity) -> Unit,
    onEditRecord: (TravelInfoRecordEntity) -> Unit,
    onDeleteRecord: (TravelInfoRecordEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search airline, ticket #, confirmation, hotel, KTN...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { onSelectType(null) },
                    label = { Text("All") }
                )
                TravelInfoType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { onSelectType(if (selectedType == type) null else type) },
                        label = { Text(type.label) }
                    )
                }
            }
        }

        if (records.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No saved travel info yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Store airlines, ticket numbers, confirmation/PNR codes, hotel bookings, or Known Traveler Numbers for 1-tap lookup and copy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(records, key = { it.id }) { rec ->
                val type = TravelInfoType.fromString(rec.recordType)
                val icon = when (type) {
                    TravelInfoType.FLIGHT -> Icons.Default.Flight
                    TravelInfoType.HOTEL -> Icons.Default.Hotel
                    TravelInfoType.CAR_RENTAL -> Icons.Default.DirectionsCar
                    TravelInfoType.LOYALTY_ID -> Icons.Default.Badge
                    TravelInfoType.OTHER -> Icons.Default.Bookmark
                }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        width = if (rec.isPinned) 1.5.dp else 1.dp,
                        color = if (rec.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Column {
                                    Text(rec.title.ifBlank { type.label }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (rec.providerName.isNotBlank()) {
                                        Text(rec.providerName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            Row {
                                IconButton(onClick = { onTogglePin(rec) }, modifier = Modifier.size(34.dp)) {
                                    Icon(
                                        imageVector = if (rec.isPinned) Icons.Default.PushPin else Icons.Default.OutlinedFlag,
                                        contentDescription = if (rec.isPinned) "Unpin from Home" else "Pin to Home",
                                        tint = if (rec.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { onEditRecord(rec) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Info", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteRecord(rec) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Info", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        if (rec.confirmationCode.isNotBlank()) {
                            CopyableFieldRow(
                                label = "Confirmation / PNR",
                                value = rec.confirmationCode,
                                onCopy = { onCopy("Confirmation", rec.confirmationCode) }
                            )
                        }
                        if (rec.ticketNumber.isNotBlank()) {
                            CopyableFieldRow(
                                label = if (type == TravelInfoType.LOYALTY_ID) "ID / KTN / Member #" else "Ticket Number",
                                value = rec.ticketNumber,
                                onCopy = { onCopy("Ticket / ID", rec.ticketNumber) }
                            )
                        }
                        if (rec.travelDateText.isNotBlank() || rec.secondaryDetails.isNotBlank()) {
                            Text(
                                text = listOf(rec.travelDateText, rec.secondaryDetails).filter { it.isNotBlank() }.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!rec.notes.isNullOrBlank()) {
                            Text(
                                text = rec.notes,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CopyableFieldRow(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.outline)
                Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
            }
            TextButton(
                onClick = onCopy,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Copy", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun TravelRatesConfigDialog(
    initial: TravelPayConfig,
    onDismiss: () -> Unit,
    onSave: (Double, Double, TravelBonusMode, Int, Boolean) -> Unit
) {
    var perDiemText by remember { mutableStateOf(initial.dailyPerDiemRate.toString()) }
    var bonusRateText by remember { mutableStateOf(initial.weeklyBonusRate.toString()) }
    var bonusMode by remember { mutableStateOf(initial.bonusMode) }
    var targetDaysText by remember { mutableStateOf(initial.targetDaysForFullBonus.toString()) }
    var includeInCheck by remember { mutableStateOf(initial.includeActiveTravelIncomeInPaycheck) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Default Travel Pay Rates") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = perDiemText,
                    onValueChange = { perDiemText = it },
                    label = { Text("Daily Per Diem ($/day)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bonusRateText,
                    onValueChange = { bonusRateText = it },
                    label = {
                        Text(
                            if (bonusMode == TravelBonusMode.PER_DAY_OUT) "Weekly Bonus Rate ($/day out)"
                            else "Weekly Bonus Amount ($)"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Weekly Bonus Formula", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                TravelBonusMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = bonusMode == mode, onClick = { bonusMode = mode })
                        Text(mode.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (bonusMode == TravelBonusMode.WEEKLY_PRORATED) {
                    OutlinedTextField(
                        value = targetDaysText,
                        onValueChange = { targetDaysText = it },
                        label = { Text("Target Days for Full Bonus (1–7)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Include active weeks in paycheck", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = includeInCheck, onCheckedChange = { includeInCheck = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    perDiemText.toDoubleOrNull() ?: initial.dailyPerDiemRate,
                    bonusRateText.toDoubleOrNull() ?: initial.weeklyBonusRate,
                    bonusMode,
                    (targetDaysText.toIntOrNull() ?: initial.targetDaysForFullBonus).coerceIn(1, 7),
                    includeInCheck
                )
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TravelWeekEditorDialog(
    initialWeek: TravelWeekEntity?,
    defaultConfig: TravelPayConfig,
    onDismiss: () -> Unit,
    onSave: (
        weekStartDate: LocalDate,
        daysOut: Int,
        perDiemRate: Double,
        weeklyBonusRate: Double,
        bonusMode: TravelBonusMode,
        targetDays: Int,
        bonusOverrideAmount: Double?,
        includeInPaycheck: Boolean,
        isPaidOut: Boolean,
        notes: String?
    ) -> Unit
) {
    val defaultMonday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    var weekStartDate by remember {
        mutableStateOf(
            initialWeek?.let { LocalDate.ofEpochDay(it.weekStartEpochDay) } ?: defaultMonday
        )
    }
    var daysOut by remember { mutableStateOf(initialWeek?.daysOut ?: 5) }
    var perDiemText by remember { mutableStateOf((initialWeek?.perDiemDailyRate ?: defaultConfig.dailyPerDiemRate).toString()) }
    var bonusRateText by remember { mutableStateOf((initialWeek?.weeklyBonusRate ?: defaultConfig.weeklyBonusRate).toString()) }
    var bonusMode by remember {
        mutableStateOf(initialWeek?.let { TravelBonusMode.fromString(it.bonusMode) } ?: defaultConfig.bonusMode)
    }
    var targetDaysText by remember {
        mutableStateOf((initialWeek?.targetDaysForFullBonus ?: defaultConfig.targetDaysForFullBonus).toString())
    }
    var customBonusText by remember { mutableStateOf(initialWeek?.bonusOverrideAmount?.toString().orEmpty()) }
    var includeInPaycheck by remember { mutableStateOf(initialWeek?.isIncludedInPaycheck ?: true) }
    var isPaidOut by remember { mutableStateOf(initialWeek?.isPaidOut ?: false) }
    var notesText by remember { mutableStateOf(initialWeek?.notes.orEmpty()) }

    val dtf = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialWeek == null) "Log Travel Week" else "Edit Travel Week & Bonus") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { weekStartDate = weekStartDate.minusWeeks(1) }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous week")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Week of ${weekStartDate.format(dtf)}", fontWeight = FontWeight.Bold)
                        Text("Ends ${weekStartDate.plusDays(6).format(dtf)}", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = { weekStartDate = weekStartDate.plusWeeks(1) }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next week")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Days Out ($daysOut / 7)", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedIconButton(onClick = { daysOut = (daysOut - 1).coerceIn(0, 7) }, enabled = daysOut > 0, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        OutlinedIconButton(onClick = { daysOut = (daysOut + 1).coerceIn(0, 7) }, enabled = daysOut < 7, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                OutlinedTextField(
                    value = perDiemText,
                    onValueChange = { perDiemText = it },
                    label = { Text("Per Diem ($/day)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bonusRateText,
                    onValueChange = { bonusRateText = it },
                    label = { Text("Weekly Bonus Rate ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TravelBonusMode.entries.forEach { mode ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = bonusMode == mode, onClick = { bonusMode = mode })
                        Text(mode.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (bonusMode == TravelBonusMode.WEEKLY_PRORATED) {
                    OutlinedTextField(
                        value = targetDaysText,
                        onValueChange = { targetDaysText = it },
                        label = { Text("Target Days for Full Bonus (1–7)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = customBonusText,
                    onValueChange = { customBonusText = it },
                    label = { Text("Custom Bonus Override $ (Optional)") },
                    placeholder = { Text("Leave blank to calculate from days out") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Trip / Client Notes (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Include in next paycheck", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = includeInPaycheck, onCheckedChange = { includeInPaycheck = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Already paid out", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = isPaidOut, onCheckedChange = { isPaidOut = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    weekStartDate,
                    daysOut,
                    perDiemText.toDoubleOrNull() ?: defaultConfig.dailyPerDiemRate,
                    bonusRateText.toDoubleOrNull() ?: defaultConfig.weeklyBonusRate,
                    bonusMode,
                    (targetDaysText.toIntOrNull() ?: defaultConfig.targetDaysForFullBonus).coerceIn(1, 7),
                    customBonusText.trim().toDoubleOrNull(),
                    includeInPaycheck,
                    isPaidOut,
                    notesText.trim().ifBlank { null }
                )
            }) { Text("Save Week") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AddRefundableExpenseDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double, String, String, String?, Boolean) -> Unit
) {
    var merchant by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Flight") }
    var tripName by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var logBankTx by remember { mutableStateOf(true) }

    val categories = remember { listOf("Flight", "Hotel", "Rental Car", "Meals", "Mileage", "Supplies", "Work Travel") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Refundable Work Expense") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant / Airline / Hotel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                OutlinedTextField(
                    value = tripName,
                    onValueChange = { tripName = it },
                    label = { Text("Trip / Job Name") },
                    placeholder = { Text("Work Trip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Receipt / Expense Note (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Also record in Transactions (updates Cash Buffer, excluded from Safe-to-Spend)",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Switch(checked = logBankTx, onCheckedChange = { logBankTx = it })
                }
            }
        },
        confirmButton = {
            val amount = amountText.toDoubleOrNull()
            Button(
                onClick = {
                    if (merchant.isNotBlank() && amount != null && amount > 0.0) {
                        onSave(
                            merchant.trim(),
                            amount,
                            category,
                            tripName.trim().ifBlank { "Work Trip" },
                            notes.trim().ifBlank { null },
                            logBankTx
                        )
                    }
                },
                enabled = merchant.isNotBlank() && amount != null && amount > 0.0
            ) { Text("Save Expense") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TravelInfoEditorDialog(
    initial: TravelInfoRecordEntity?,
    onDismiss: () -> Unit,
    onSave: (TravelInfoType, String, String, String, String, String, String, String?, Boolean) -> Unit
) {
    var recordType by remember {
        mutableStateOf(initial?.let { TravelInfoType.fromString(it.recordType) } ?: TravelInfoType.FLIGHT)
    }
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var providerName by remember { mutableStateOf(initial?.providerName.orEmpty()) }
    var confirmationCode by remember { mutableStateOf(initial?.confirmationCode.orEmpty()) }
    var ticketNumber by remember { mutableStateOf(initial?.ticketNumber.orEmpty()) }
    var travelDateText by remember { mutableStateOf(initial?.travelDateText.orEmpty()) }
    var secondaryDetails by remember { mutableStateOf(initial?.secondaryDetails.orEmpty()) }
    var notes by remember { mutableStateOf(initial?.notes.orEmpty()) }
    var isPinned by remember { mutableStateOf(initial?.isPinned ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Save Travel Info" else "Edit Travel Info") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TravelInfoType.entries.forEach { t ->
                        FilterChip(
                            selected = recordType == t,
                            onClick = { recordType = t },
                            label = { Text(t.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (e.g. ORD to DFW Flight / Hilton Downtown)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = providerName,
                    onValueChange = { providerName = it },
                    label = { Text("Airline / Hotel / Provider") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmationCode,
                    onValueChange = { confirmationCode = it },
                    label = { Text("Confirmation / PNR Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ticketNumber,
                    onValueChange = { ticketNumber = it },
                    label = {
                        Text(if (recordType == TravelInfoType.LOYALTY_ID) "KTN / Frequent Flyer / ID #" else "Ticket Number")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = travelDateText,
                    onValueChange = { travelDateText = it },
                    label = { Text("Dates / Time") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = secondaryDetails,
                    onValueChange = { secondaryDetails = it },
                    label = { Text("Seat, Flight #, Address, or Terminal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Extra Notes (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pin to Home Travel Widget", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = isPinned, onCheckedChange = { isPinned = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        recordType,
                        title.trim().ifBlank { providerName.trim().ifBlank { recordType.label } },
                        providerName.trim(),
                        confirmationCode.trim(),
                        ticketNumber.trim(),
                        travelDateText.trim(),
                        secondaryDetails.trim(),
                        notes.trim().ifBlank { null },
                        isPinned
                    )
                },
                enabled = title.isNotBlank() || providerName.isNotBlank() || ticketNumber.isNotBlank() || confirmationCode.isNotBlank()
            ) { Text("Save Info") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

internal fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
