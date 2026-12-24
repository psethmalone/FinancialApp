/**
 * What this file is:
 * This is the Jetpack Compose UI for the Work Travel Hub (`TravelScreen`). It has 3 tabs:
 * 1. `Per Diem & Bonus` — tracks weekly days out (0–7), daily per diem, Business vs CAT weekly
 *    bonuses, active work pay period totals, and archived Pay Period History.
 * 2. `Refundable` — tracks work-reimbursable expenses (Gas, Airfare, Laundry, Hotel, etc.), OCR
 *    receipt photos, bidirectional editing synced with bank transactions, batch trip reconciliation,
 *    and CSV expense report sharing.
 * 3. `Travel Vault` — searchable cards for Flight/Hotel/Rental/KTN/Loyalty info linked by Deployment
 *    Name and Yard # to qualifying receipt-backed expenses.
 *
 * How it connects to the rest of the app:
 * - Reads `TravelUiState` from `TravelViewModel` and sends `TravelUiEvent` actions on every user tap.
 * - Opens `TravelVaultRecordDetailSheet` (from `TravelVaultRecordSheet.kt`) when tapping a Vault card.
 * - Reuses `AddReceiptItemDialog`, `EditReceiptItemDialog`, and `ReceiptDatePickerRow` from
 *   `ui/transactions/` for editing itemized receipt line items and dates.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to edit: tab names, button text, `TRAVEL_RECEIPT_CATEGORIES`, card colors/corner shapes,
 *   and CSV column headers in `onExportTripSummary`.
 * - Leave alone: `viewModel.onEvent(...)` wiring, `remember(...)` keys, `LazyColumn` `key = ...` values,
 *   and camera/gallery launcher contracts (`ActivityResultContracts`).
 */
package com.example.financehome.ui.travel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.ReceiptItemCategory
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.TravelSchedulePartition
import com.example.financehome.domain.TravelWeekBreakdown
import com.example.financehome.service.ParsedReceipt
import com.example.financehome.ui.theme.ColorExpense
import com.example.financehome.ui.theme.ColorIncome
import com.example.financehome.ui.theme.ColorWarning
import com.example.financehome.ui.transactions.AddCustomCategoryDialog
import com.example.financehome.ui.transactions.AddReceiptItemDialog
import com.example.financehome.ui.transactions.EditReceiptItemDialog
import com.example.financehome.ui.transactions.ReceiptDatePickerRow
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Defines the 3 main tabs shown at the top of the Work Travel Hub. */
private enum class TravelTab(val label: String, val icon: ImageVector) {
    PER_DIEM_BONUS("Per Diem & Bonus", Icons.Default.AttachMoney),
    REFUNDABLE("Refundable", Icons.Default.ReceiptLong),
    VAULT("Travel Vault", Icons.Default.FlightTakeoff)
}

/**
 * Main Work Travel Hub screen.
 * Coordinates the top summary strip, 3-tab switcher, top-right Rates Editor button (`Tune` icon),
 * tab-specific "+" floating action button, and all modal sheets/dialogs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelScreen(
    viewModel: TravelViewModel,
    onBack: () -> Unit,
    onSnapTravelReceipt: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // Subscribe to live state from `TravelViewModel`; Compose redraws automatically when saved data changes.
    val uiState by viewModel.uiState.collectAsState()
    val config = uiState.travelPayConfig
    val summary = uiState.summary
    val schedulePartition = uiState.schedulePartition
    val refundableExpenses = uiState.refundableExpenses
    val infoSearchQuery = uiState.infoSearchQuery
    val selectedInfoType = uiState.selectedInfoType
    val allInfoRecords = uiState.allInfoRecords
    val filteredInfoRecords = uiState.filteredInfoRecords

    // Build suggestion chip lists for Trip/Deployment Names and Yard #s across all expenses & vault cards.
    val availableTripNames = remember(refundableExpenses, allInfoRecords) {
        (refundableExpenses.map { it.tripName.trim() } +
            allInfoRecords.mapNotNull { it.tripName?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
    }
    val availableYardNumbers = remember(refundableExpenses, allInfoRecords) {
        (refundableExpenses.mapNotNull { it.yardNumber?.trim() } +
            allInfoRecords.mapNotNull { it.yardNumber?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
    }

    // Saveable UI state preserves the active tab and open detail sheets across rotation/recreation.
    var activeTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val activeTab = TravelTab.entries[activeTabIndex.coerceIn(0, TravelTab.entries.lastIndex)]
    var showEditRatesDialog by remember { mutableStateOf(false) }
    var editingWeek by remember { mutableStateOf<TravelWeekEntity?>(null) }
    var showNewWeekDialog by remember { mutableStateOf(false) }
    var showAddRefundableDialog by remember { mutableStateOf(false) }
    var inspectingExpenseId by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectingVaultRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var returnToVaultRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteWeek by remember { mutableStateOf<TravelWeekEntity?>(null) }
    var pendingDeleteExpense by remember { mutableStateOf<RefundableExpenseEntity?>(null) }
    var pendingDeleteInfoRecord by remember { mutableStateOf<TravelInfoRecordEntity?>(null) }
    var reimbursingExpense by remember { mutableStateOf<RefundableExpenseEntity?>(null) }
    var batchReimbursingTarget by remember { mutableStateOf<Triple<String?, Int, Double>?>(null) }
    var trackingUnlinkedTx by remember { mutableStateOf<Transaction?>(null) }
    var refundableFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var editingInfoRecord by remember { mutableStateOf<TravelInfoRecordEntity?>(null) }
    var showNewInfoDialog by remember { mutableStateOf(false) }

    // Keep independent scroll positions per tab so scrolling collapses the ExtendedFAB smoothly.
    val perDiemListState = rememberLazyListState()
    val refundableListState = rememberLazyListState()
    val vaultListState = rememberLazyListState()
    val activeListState = when (activeTab) {
        TravelTab.PER_DIEM_BONUS -> perDiemListState
        TravelTab.REFUNDABLE -> refundableListState
        TravelTab.VAULT -> vaultListState
    }
    val isFabExpanded by remember(activeListState) {
        derivedStateOf {
            activeListState.firstVisibleItemIndex == 0 && activeListState.firstVisibleItemScrollOffset < 40
        }
    }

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
                // Top-right slider/tune button opens the default Travel Rates Editor dialog.
                actions = {
                    IconButton(onClick = { showEditRatesDialog = true }) {
                        Icon(Icons.Default.Tune, contentDescription = "Edit Default Travel Rates")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                expanded = isFabExpanded,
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
            // Top 3-stat Travel Summary Strip: Per Diem (Tax-Free) | Travel Bonus | Pending Refunds.
            val pendingRefundTotal = summary.pendingReimbursementTotal + summary.submittedReimbursementTotal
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
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "PER DIEM",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                        Text(
                            text = "+${currencyFormat.format(summary.activePerDiemIncome)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = ColorIncome,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Tax-Free",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    VerticalDivider(
                        modifier = Modifier.height(34.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "BONUS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                        Text(
                            text = "+${currencyFormat.format(summary.activeBonusIncome)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = ColorIncome,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${summary.activeWeeksCount} wk • ${summary.activeDaysOutTotal}d",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    VerticalDivider(
                        modifier = Modifier.height(34.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "REFUNDS",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1
                        )
                        Text(
                            text = currencyFormat.format(pendingRefundTotal),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (pendingRefundTotal > 0.0) ColorWarning else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Pending",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            // Tab switcher
            TabRow(selectedTabIndex = activeTab.ordinal) {
                TravelTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTabIndex = tab.ordinal },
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
                        schedulePartition = schedulePartition,
                        currencyFormat = currencyFormat,
                        listState = perDiemListState,
                        onAdjustDays = { week, delta ->
                            viewModel.onEvent(TravelUiEvent.AdjustWeekDaysOut(week, delta))
                        },
                        onToggleAutoIncrement = { week ->
                            viewModel.onEvent(TravelUiEvent.ToggleWeekAutoIncrement(week))
                        },
                        onToggleCatSupport = { week ->
                            viewModel.onEvent(TravelUiEvent.ToggleWeekCatSupport(week))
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
                            pendingDeleteWeek = week
                        }
                    )
                }

                TravelTab.REFUNDABLE -> {
                    RefundableExpensesTab(
                        expenses = refundableExpenses,
                        unlinkedReimbursableTxs = uiState.unlinkedReimbursableTransactions,
                        linkedTransactionsByExpenseId = uiState.linkedTransactionsByExpenseId,
                        selectedStatusFilter = refundableFilter,
                        onSelectStatusFilter = { refundableFilter = it },
                        currencyFormat = currencyFormat,
                        listState = refundableListState,
                        onSnapTravelReceipt = onSnapTravelReceipt,
                        onOpenExpenseDetail = { expense ->
                            returnToVaultRecordId = null
                            inspectingExpenseId = expense.id
                        },
                        onTrackUnlinkedTransaction = { tx ->
                            trackingUnlinkedTx = tx
                        },
                        onMarkSubmitted = { expense ->
                            viewModel.onEvent(
                                TravelUiEvent.UpdateRefundableStatus(expense, RefundableStatus.SUBMITTED)
                            )
                        },
                        onMarkReimbursedClick = { expense ->
                            reimbursingExpense = expense
                        },
                        onBatchMarkSubmitted = { tripName ->
                            viewModel.onEvent(
                                TravelUiEvent.BatchUpdateTripStatus(
                                    tripName = tripName,
                                    newStatus = RefundableStatus.SUBMITTED
                                )
                            )
                        },
                        onBatchMarkReimbursedClick = { tripName, count, totalAmount ->
                            batchReimbursingTarget = Triple(tripName, count, totalAmount)
                        },
                        // Builds a valid RFC-4180 CSV expense report file in cache and shares it via FileProvider,
                        // falling back cleanly to plain-text CSV sharing if FileProvider fails.
                        onExportTripSummary = { selectedTrip ->
                            val exportList = refundableExpenses.filter { exp ->
                                selectedTrip == null || exp.tripName.trim().ifBlank { "Work Trip" }.equals(selectedTrip, ignoreCase = true)
                            }.sortedBy { it.expenseDateMillis }
                            if (exportList.isEmpty()) {
                                Toast.makeText(context, "No expenses to export for this trip", Toast.LENGTH_SHORT).show()
                            } else {
                                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                                val title = selectedTrip ?: "All Work Travel"
                                val csv = buildString {
                                    appendLine("Date,Merchant,Category,Amount,Trip,Yard #,Status,ReceiptAttached,Conf #,Ticket #")
                                    exportList.forEach { e ->
                                        val hasRec = if (!e.receiptImageUri.isNullOrBlank()) "Yes" else "No"
                                        appendLine(
                                            listOf(
                                                escapeCsvField(fmt.format(Date(e.expenseDateMillis))),
                                                escapeCsvField(e.merchant),
                                                escapeCsvField(e.category),
                                                escapeCsvField(String.format(Locale.US, "%.2f", e.amount)),
                                                escapeCsvField(e.tripName),
                                                escapeCsvField(e.yardNumber.orEmpty()),
                                                escapeCsvField(e.status),
                                                escapeCsvField(hasRec),
                                                escapeCsvField(e.confirmationCode.orEmpty()),
                                                escapeCsvField(e.ticketNumber.orEmpty())
                                            ).joinToString(",")
                                        )
                                    }
                                }
                                val safeSlug = title.lowercase(Locale.US)
                                    .replace(Regex("[^a-z0-9]+"), "_")
                                    .trim('_')
                                    .ifBlank { "work_travel" }
                                try {
                                    val exportFile = File(context.cacheDir, "expense_report_${safeSlug}_${System.currentTimeMillis()}.csv")
                                    exportFile.writeText(csv)
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        exportFile
                                    )
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_SUBJECT, "Expense Report - $title")
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Export Expense Report"))
                                } catch (_: Exception) {
                                    val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/csv"
                                        putExtra(Intent.EXTRA_SUBJECT, "Expense Report - $title")
                                        putExtra(Intent.EXTRA_TEXT, csv)
                                    }
                                    context.startActivity(Intent.createChooser(fallbackIntent, "Export Expense Report"))
                                }
                            }
                        },
                        onDeleteExpense = { expense ->
                            pendingDeleteExpense = expense
                        }
                    )
                }

                TravelTab.VAULT -> {
                    TravelInfoVaultTab(
                        records = filteredInfoRecords,
                        vaultExpensesByRecordId = uiState.vaultExpensesByRecordId,
                        searchQuery = infoSearchQuery,
                        onSearchQueryChange = {
                            viewModel.onEvent(TravelUiEvent.UpdateInfoSearchQuery(it))
                        },
                        selectedType = selectedInfoType,
                        onSelectType = {
                            viewModel.onEvent(TravelUiEvent.SelectInfoType(it))
                        },
                        listState = vaultListState,
                        onRecordClick = { rec ->
                            inspectingVaultRecordId = rec.id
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
                            pendingDeleteInfoRecord = rec
                        }
                    )
                }
            }
        }
    }

    // --- Modal dialogs and bottom sheets triggered by buttons/cards above ---
    if (showEditRatesDialog) {
        TravelRatesConfigDialog(
            initial = config,
            onDismiss = { showEditRatesDialog = false },
            onSave = { perDiem, businessBonusRate, catBonusRate, mode, targetDays, includeInCheck ->
                viewModel.onEvent(
                    TravelUiEvent.UpdateDefaultConfig(
                        dailyPerDiemRate = perDiem,
                        weeklyBonusRate = businessBonusRate,
                        bonusMode = mode,
                        targetDaysForFullBonus = targetDays,
                        includeActiveInPaycheck = includeInCheck,
                        catSupportWeeklyBonus = catBonusRate
                    )
                )
                showEditRatesDialog = false
            }
        )
    }

    if (showNewWeekDialog) {
        TravelWeekEditorDialog(
            initialWeek = editingWeek,
            defaultConfig = config,
            paycheckConfig = uiState.paycheckConfig,
            onDismiss = { showNewWeekDialog = false },
            onSave = { startDate, daysOut, perDiemRate, bonusRate, bonusMode, targetDays, bonusOverride, includeInCheck, isPaidOut, notes, isCatSupport, autoIncrementDays, tripStartDate ->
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
                        notes = notes,
                        isCatSupport = isCatSupport,
                        autoIncrementDays = autoIncrementDays,
                        tripStartDate = tripStartDate
                    )
                )
                showNewWeekDialog = false
            }
        )
    }

    if (showAddRefundableDialog) {
        AddRefundableExpenseDialog(
            availableTripNames = availableTripNames,
            availableYardNumbers = availableYardNumbers,
            onDismiss = { showAddRefundableDialog = false },
            onCreateCaptureUri = { viewModel.createReceiptCaptureFile() },
            onSavePickedUri = { uri -> viewModel.savePickedImageToInternalStorage(uri) },
            onScanReceipt = { uriStr -> viewModel.scanReceiptOnly(uriStr) },
            onSave = { merchant, amount, category, tripName, yardNumber, confirmationCode, ticketNumber, notes, logBankTx, receiptUri ->
                viewModel.onEvent(
                    TravelUiEvent.AddRefundableExpense(
                        merchant = merchant,
                        amount = amount,
                        category = category,
                        tripName = tripName,
                        notes = notes,
                        alsoLogBankTransaction = logBankTx,
                        receiptImageUri = receiptUri,
                        yardNumber = yardNumber,
                        confirmationCode = confirmationCode,
                        ticketNumber = ticketNumber
                    )
                )
                showAddRefundableDialog = false
            }
        )
    }

    // Look up the live expense by ID so edits inside the bottom sheet update the sheet immediately.
    val inspectingExpense = remember(inspectingExpenseId, refundableExpenses) {
        inspectingExpenseId?.let { id -> refundableExpenses.firstOrNull { it.id == id } }
    }
    if (inspectingExpense != null) {
        val expenseReceiptItems by viewModel.getReceiptItemsForExpense(inspectingExpense)
            .collectAsState(initial = emptyList())
        val linkedTransaction = uiState.linkedTransactionsByExpenseId[inspectingExpense.id]

        TravelExpenseDetailSheet(
            expense = inspectingExpense,
            linkedTransaction = linkedTransaction,
            candidateTransactions = uiState.candidateTransactionsForLinking,
            receiptItems = expenseReceiptItems,
            isScanning = uiState.isScanningReceipt,
            currencyFormat = currencyFormat,
            availableTripNames = availableTripNames,
            availableYardNumbers = availableYardNumbers,
            onDismiss = {
                inspectingExpenseId = null
                returnToVaultRecordId?.let { vaultId ->
                    inspectingVaultRecordId = vaultId
                    returnToVaultRecordId = null
                }
            },
            onCopy = { label, value -> copyToClipboard(context, label, value) },
            onUpdateDetails = { merchant, amount, category, expenseDateMillis, tripName, yardNumber, notes, confirmationCode, ticketNumber ->
                viewModel.onEvent(
                    TravelUiEvent.UpdateRefundableExpenseDetails(
                        expense = inspectingExpense,
                        tripName = tripName,
                        yardNumber = yardNumber,
                        notes = notes,
                        confirmationCode = confirmationCode,
                        ticketNumber = ticketNumber,
                        merchant = merchant,
                        amount = amount,
                        category = category,
                        expenseDateMillis = expenseDateMillis
                    )
                )
            },
            onUpdateStatus = { newStatus ->
                if (newStatus == RefundableStatus.REIMBURSED) {
                    reimbursingExpense = inspectingExpense
                } else {
                    viewModel.onEvent(TravelUiEvent.UpdateRefundableStatus(inspectingExpense, newStatus))
                }
            },
            onCreateCaptureUri = { viewModel.createReceiptCaptureFile() },
            onSavePickedUri = { uri -> viewModel.savePickedImageToInternalStorage(uri) },
            onAttachReceipt = { uriStr ->
                viewModel.onEvent(TravelUiEvent.AttachExpenseReceipt(inspectingExpense.id, uriStr))
            },
            onRemoveReceipt = {
                viewModel.onEvent(TravelUiEvent.RemoveExpenseReceipt(inspectingExpense))
            },
            onAddReceiptItem = { item ->
                viewModel.onEvent(TravelUiEvent.AddExpenseReceiptItem(inspectingExpense, item))
            },
            onUpdateReceiptItem = { item ->
                viewModel.onEvent(TravelUiEvent.UpdateExpenseReceiptItem(item))
            },
            onDeleteReceiptItem = { item ->
                viewModel.onEvent(TravelUiEvent.DeleteExpenseReceiptItem(item))
            },
            onLinkTransaction = { tx ->
                viewModel.onEvent(TravelUiEvent.LinkTransactionToExpense(inspectingExpense.id, tx))
            },
            onCreateBankTransaction = {
                viewModel.onEvent(TravelUiEvent.CreateBankTransactionForExpense(inspectingExpense))
            },
            onDeleteExpense = {
                pendingDeleteExpense = inspectingExpense
            }
        )
    }

    trackingUnlinkedTx?.let { tx ->
        TrackUnlinkedExpenseDialog(
            transaction = tx,
            availableTripNames = availableTripNames,
            availableYardNumbers = availableYardNumbers,
            currencyFormat = currencyFormat,
            onDismiss = { trackingUnlinkedTx = null },
            onConfirm = { tripName, yardNumber ->
                viewModel.onEvent(
                    TravelUiEvent.SetTransactionReimbursementStatus(
                        transaction = tx,
                        newStatus = tx.reimbursementStatus.takeIf { it != RefundableStatus.NONE } ?: RefundableStatus.PENDING,
                        tripName = tripName,
                        yardNumber = yardNumber
                    )
                )
                trackingUnlinkedTx = null
            }
        )
    }

    // Confirmation popup when marking a single expense Reimbursed: lets you credit your Cash Buffer or just update status.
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

    // Confirmation popup for Batch Reimburse: settles all open expenses in the chosen trip at once.
    batchReimbursingTarget?.let { (tripName, count, totalAmount) ->
        val scopeLabel = tripName ?: "all open work trips"
        AlertDialog(
            onDismissRequest = { batchReimbursingTarget = null },
            title = { Text("Batch Reimburse ($count)") },
            text = {
                Text(
                    "Mark $count open expense(s) totaling ${currencyFormat.format(totalAmount)} under \"$scopeLabel\" as reimbursed? " +
                        "You can also log incoming reimbursement credit(s) in Transactions."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.onEvent(
                        TravelUiEvent.BatchUpdateTripStatus(
                            tripName = tripName,
                            newStatus = RefundableStatus.REIMBURSED,
                            alsoLogReimbursementCredit = true
                        )
                    )
                    batchReimbursingTarget = null
                }) {
                    Text("Mark & Credit Bank")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        viewModel.onEvent(
                            TravelUiEvent.BatchUpdateTripStatus(
                                tripName = tripName,
                                newStatus = RefundableStatus.REIMBURSED,
                                alsoLogReimbursementCredit = false
                            )
                        )
                        batchReimbursingTarget = null
                    }) {
                        Text("Status Only")
                    }
                    TextButton(onClick = { batchReimbursingTarget = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // Look up the selected Travel Vault card by ID from unfiltered records so search filters never blank out the sheet.
    val inspectingVaultRecord = remember(inspectingVaultRecordId, allInfoRecords) {
        inspectingVaultRecordId?.let { id -> allInfoRecords.firstOrNull { it.id == id } }
    }
    if (inspectingVaultRecord != null) {
        val qualifyingExpenses = uiState.vaultExpensesByRecordId[inspectingVaultRecord.id].orEmpty()
        TravelVaultRecordDetailSheet(
            record = inspectingVaultRecord,
            receiptedDeploymentExpenses = qualifyingExpenses,
            currencyFormat = currencyFormat,
            onDismiss = { inspectingVaultRecordId = null },
            onCopy = { label, value -> copyToClipboard(context, label, value) },
            onEditRecord = {
                editingInfoRecord = inspectingVaultRecord
                showNewInfoDialog = true
            },
            onInspectExpense = { expense ->
                // Close Vault sheet before opening Expense sheet so two ModalBottomSheets never stack.
                returnToVaultRecordId = inspectingVaultRecordId
                inspectingVaultRecordId = null
                inspectingExpenseId = expense.id
            }
        )
    }

    // Confirmation dialogs before deleting travel weeks, refundable expenses, or Travel Vault records.
    pendingDeleteWeek?.let { week ->
        AlertDialog(
            onDismissRequest = { pendingDeleteWeek = null },
            title = { Text("Delete Travel Week?") },
            text = { Text("Remove ${week.weekLabel} and its per diem / bonus tracking?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(TravelUiEvent.DeleteTravelWeek(week))
                        pendingDeleteWeek = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteWeek = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteExpense?.let { expense ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExpense = null },
            title = { Text("Delete Refundable Expense?") },
            text = {
                Text(
                    "Remove ${expense.merchant} (${currencyFormat.format(expense.amount)}) from refundable travel tracking? Any linked bank transaction will stay intact."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(TravelUiEvent.DeleteRefundableExpense(expense))
                        if (inspectingExpenseId == expense.id) {
                            inspectingExpenseId = null
                            returnToVaultRecordId?.let { vaultId ->
                                inspectingVaultRecordId = vaultId
                                returnToVaultRecordId = null
                            }
                        }
                        pendingDeleteExpense = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteExpense = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteInfoRecord?.let { rec ->
        val recordLabel = rec.title.ifBlank { rec.providerName.ifBlank { "Travel Info" } }
        AlertDialog(
            onDismissRequest = { pendingDeleteInfoRecord = null },
            title = { Text("Delete Travel Vault Card?") },
            text = { Text("Permanently remove \"$recordLabel\" from Travel Vault?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.onEvent(TravelUiEvent.DeleteTravelInfo(rec))
                        if (inspectingVaultRecordId == rec.id) {
                            inspectingVaultRecordId = null
                        }
                        pendingDeleteInfoRecord = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteInfoRecord = null }) { Text("Cancel") }
            }
        )
    }

    if (showNewInfoDialog) {
        TravelInfoEditorDialog(
            initial = editingInfoRecord,
            availableTripNames = availableTripNames,
            availableYardNumbers = availableYardNumbers,
            onDismiss = { showNewInfoDialog = false },
            onSave = { type, title, provider, conf, ticket, dateText, details, notes, isPinned, tripName, yardNumber ->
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
                        isPinned = isPinned,
                        tripName = tripName,
                        yardNumber = yardNumber
                    )
                )
                showNewInfoDialog = false
            }
        )
    }
}

/**
 * Tab 1 ("Per Diem & Bonus"):
 * Displays the current Active Work Pay Period banner, active `TravelWeekCard` items, and
 * collapsible archived `Pay Period History` groups for ended pay periods or paid-out weeks.
 */
@Composable
private fun PerDiemBonusTab(
    config: TravelPayConfig,
    schedulePartition: TravelSchedulePartition,
    currencyFormat: NumberFormat,
    listState: LazyListState,
    onAdjustDays: (TravelWeekEntity, Int) -> Unit,
    onToggleAutoIncrement: (TravelWeekEntity) -> Unit,
    onToggleCatSupport: (TravelWeekEntity) -> Unit,
    onEditWeek: (TravelWeekEntity) -> Unit,
    onToggleIncluded: (TravelWeekEntity) -> Unit,
    onTogglePaidOut: (TravelWeekEntity) -> Unit,
    onDeleteWeek: (TravelWeekEntity) -> Unit
) {
    // Remembers which archived pay period cards are expanded/collapsed (keyed by period start day).
    val expandedHistoryPeriods = remember { mutableStateMapOf<Long, Boolean>() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active Pay Schedule Banner Card
        if (schedulePartition.activePeriodLabel.isNotBlank()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "ACTIVE WORK PAY PERIOD",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = schedulePartition.activePeriodLabel,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "Per diem & bonus auto-archive to History when period ends",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "+${currencyFormat.format(schedulePartition.activeCombinedTotal)}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = ColorIncome
                            )
                            Text(
                                text = "${schedulePartition.activeDaysOutTotal} days out",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (schedulePartition.activeWeeks.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.WorkOutline, contentDescription = null, modifier = Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = if (schedulePartition.historyGroups.isEmpty()) {
                                "No travel weeks logged yet"
                            } else {
                                "No active weeks in ${schedulePartition.activePeriodLabel}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Tap \"Log Travel Week\" to track days out, per diem, and your editable weekly bonus aligned to your work pay period.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(schedulePartition.activeWeeks, key = { it.week.id }) { item ->
                TravelWeekCard(
                    item = item,
                    config = config,
                    currencyFormat = currencyFormat,
                    onAdjustDays = onAdjustDays,
                    onToggleAutoIncrement = onToggleAutoIncrement,
                    onToggleCatSupport = onToggleCatSupport,
                    onEditWeek = onEditWeek,
                    onToggleIncluded = onToggleIncluded,
                    onTogglePaidOut = onTogglePaidOut,
                    onDeleteWeek = onDeleteWeek
                )
            }
        }

        // Pay Period History Section (ended pay periods or paid-out weeks)
        if (schedulePartition.historyGroups.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Pay Period History (${schedulePartition.historyGroups.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Expand the most recent archived pay period (`index == 0`) by default, keeping older ones collapsed.
            schedulePartition.historyGroups.forEachIndexed { index, group ->
                val isExpanded = expandedHistoryPeriods[group.periodStartEpochDay] ?: (index == 0)
                item(key = "hist_${group.periodStartEpochDay}") {
                    Card(
                        onClick = { expandedHistoryPeriods[group.periodStartEpochDay] = !isExpanded },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = group.periodLabel,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = "${group.weekBreakdowns.size} wk • ${group.totalDaysOut} days • " +
                                            "Per diem ${currencyFormat.format(group.perDiemTotal)} • Bonus ${currencyFormat.format(group.bonusTotal)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "+${currencyFormat.format(group.combinedTotal)}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                            color = ColorIncome
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surface
                                        ) {
                                            Text(
                                                text = if (group.isAllPaidOut) "Paid" else "Ended",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse period" else "Expand period",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                if (isExpanded) {
                    items(group.weekBreakdowns, key = { "hist_wk_${it.week.id}" }) { item ->
                        TravelWeekCard(
                            item = item,
                            config = config,
                            currencyFormat = currencyFormat,
                            onAdjustDays = onAdjustDays,
                            onToggleAutoIncrement = onToggleAutoIncrement,
                            onToggleCatSupport = onToggleCatSupport,
                            onEditWeek = onEditWeek,
                            onToggleIncluded = onToggleIncluded,
                            onTogglePaidOut = onTogglePaidOut,
                            onDeleteWeek = onDeleteWeek
                        )
                    }
                }
            }
        }
    }
}

/**
 * Card for a single logged travel week (`item`).
 * Lets you:
 * - Toggle strictly this week between Business Support and CAT Support bonus rates.
 * - Tap `-` / `+` on Days Out (0 to 7) and watch Per Diem & Weekly Bonus progress bars grow live.
 * - Toggle "In Paycheck" or "Mark Paid", open the full "Edit Bonus" dialog, or delete the week.
 */
@Composable
private fun TravelWeekCard(
    item: TravelWeekBreakdown,
    config: TravelPayConfig,
    currencyFormat: NumberFormat,
    onAdjustDays: (TravelWeekEntity, Int) -> Unit,
    onToggleAutoIncrement: (TravelWeekEntity) -> Unit,
    onToggleCatSupport: (TravelWeekEntity) -> Unit,
    onEditWeek: (TravelWeekEntity) -> Unit,
    onToggleIncluded: (TravelWeekEntity) -> Unit,
    onTogglePaidOut: (TravelWeekEntity) -> Unit,
    onDeleteWeek: (TravelWeekEntity) -> Unit
) {
    val week = item.week
    val tierLabel = if (week.isCatSupport) "CAT Support" else "Business Support"
    // Convert earned dollars vs weekly maximum into 0.0..1.0 ratios for the two progress bars.
    val perDiemFraction = if (item.perDiemMaxForWeek > 0.0) {
        (item.perDiemTotal / item.perDiemMaxForWeek).toFloat().coerceIn(0f, 1f)
    } else 0f
    val bonusFraction = if (item.weeklyBonusMaxForWeek > 0.0) {
        (item.weeklyBonusTotal / item.weeklyBonusMaxForWeek).toFloat().coerceIn(0f, 1f)
    } else 0f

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
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(week.weekLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${formatCompactCurrency(week.perDiemDailyRate)}/day • $tierLabel",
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

            // Per-week Business Support vs CAT Support toggle (isolated strictly to this week)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Support Tier",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !week.isCatSupport,
                        onClick = { if (week.isCatSupport) onToggleCatSupport(week) },
                        label = {
                            Text(
                                "Business (${formatCompactCurrency(config.businessSupportWeeklyBonus)})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                    FilterChip(
                        selected = week.isCatSupport,
                        onClick = { if (!week.isCatSupport) onToggleCatSupport(week) },
                        label = {
                            Text(
                                "CAT (${formatCompactCurrency(config.catSupportWeeklyBonus)})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                    if (item.clampedDaysOut < 7 && !week.isPaidOut) {
                        AssistChip(
                            onClick = { onAdjustDays(week, 1) },
                            label = {
                                Text(
                                    "+1d",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }
            }

            // Stepper row: tapping - / + adjusts Days Out (0..7) and grows Per Diem & Bonus bars.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Days Out This Week", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    if (week.autoIncrementDays && !week.isPaidOut) {
                        val startFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
                        val dayOneText = week.tripStartEpochDay?.let { LocalDate.ofEpochDay(it).format(startFmt) }
                        Text(
                            text = if (dayOneText != null) "Auto +1/day (Day 1: $dayOneText)" else "Auto +1/day active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedIconButton(
                        onClick = { onAdjustDays(week, -1) },
                        enabled = item.clampedDaysOut > 0,
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp).size(40.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease days out", modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "${item.clampedDaysOut} / 7 days",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    OutlinedIconButton(
                        onClick = { onAdjustDays(week, 1) },
                        enabled = item.clampedDaysOut < 7,
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp).size(40.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Increase days out", modifier = Modifier.size(16.dp))
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Per Diem", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        Text(
                            text = "${formatCompactCurrency(item.perDiemTotal)} / ${formatCompactCurrency(item.perDiemMaxForWeek)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            progress = { perDiemFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surface
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (week.bonusOverrideAmount != null) "Weekly Bonus (Custom)" else "Weekly Bonus",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (week.bonusOverrideAmount != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                        Text(
                            text = "${formatCompactCurrency(item.weeklyBonusTotal)} / ${formatCompactCurrency(item.weeklyBonusMaxForWeek)}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            progress = { bonusFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = ColorIncome,
                            trackColor = MaterialTheme.colorScheme.surface
                        )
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
                if (!week.isPaidOut) {
                    FilterChip(
                        selected = week.autoIncrementDays,
                        onClick = { onToggleAutoIncrement(week) },
                        label = { Text("Auto +1/day") },
                        leadingIcon = if (week.autoIncrementDays) {
                            { Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        } else null
                    )
                }
                OutlinedButton(
                    onClick = { onEditWeek(week) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit Bonus")
                }
                IconButton(
                    onClick = { onDeleteWeek(week) },
                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Travel Week", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/**
 * Tab 2 ("Refundable"):
 * Tracks work expenses awaiting reimbursement. Includes:
 * - Reimbursement Tracker summary card (Pending / Submitted / Reimbursed + Snap Travel Receipt button).
 * - Quick Batch Reconcile card (submit, reimburse, or share a CSV summary for a selected trip).
 * - Instant Sync banner for work-tagged bank transactions not yet assigned to a trip container.
 * - Status filter chips and detailed expense cards showing receipt, bank-link, and Yard # badges.
 */
@Composable
private fun RefundableExpensesTab(
    expenses: List<RefundableExpenseEntity>,
    unlinkedReimbursableTxs: List<Transaction>,
    linkedTransactionsByExpenseId: Map<String, Transaction>,
    selectedStatusFilter: String?,
    onSelectStatusFilter: (String?) -> Unit,
    currencyFormat: NumberFormat,
    listState: LazyListState,
    onSnapTravelReceipt: (() -> Unit)?,
    onOpenExpenseDetail: (RefundableExpenseEntity) -> Unit,
    onTrackUnlinkedTransaction: (Transaction) -> Unit,
    onMarkSubmitted: (RefundableExpenseEntity) -> Unit,
    onMarkReimbursedClick: (RefundableExpenseEntity) -> Unit,
    onBatchMarkSubmitted: (String?) -> Unit,
    onBatchMarkReimbursedClick: (String?, Int, Double) -> Unit,
    onExportTripSummary: (String?) -> Unit,
    onDeleteExpense: (RefundableExpenseEntity) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    val outstandingExpenses = remember(expenses) {
        expenses.filter { RefundableStatus.isOutstanding(it.status) }
    }
    val openTrips = remember(outstandingExpenses) {
        outstandingExpenses.map { it.tripName.trim().ifBlank { "Work Trip" } }.distinct()
    }
    var selectedBatchTrip by remember(openTrips) {
        mutableStateOf(openTrips.firstOrNull())
    }
    val batchScopeExpenses = remember(outstandingExpenses, selectedBatchTrip) {
        val trip = selectedBatchTrip
        if (trip == null) {
            outstandingExpenses
        } else {
            outstandingExpenses.filter { it.tripName.trim().ifBlank { "Work Trip" }.equals(trip, ignoreCase = true) }
        }
    }
    val batchPendingCount = batchScopeExpenses.count { it.status == RefundableStatus.PENDING }
    val batchOpenCount = batchScopeExpenses.size
    val batchOpenTotal = batchScopeExpenses.sumOf { it.amount }
    val pendingTotal = remember(expenses) {
        expenses.filter { it.status == RefundableStatus.PENDING }.sumOf { it.amount }
    }
    val submittedTotal = remember(expenses) {
        expenses.filter { it.status == RefundableStatus.SUBMITTED }.sumOf { it.amount }
    }
    val reimbursedTotal = remember(expenses) {
        expenses.filter { it.status == RefundableStatus.REIMBURSED }.sumOf { it.reimbursedAmount }
    }
    val outstandingTotal = pendingTotal + submittedTotal
    val totalTracked = outstandingTotal + reimbursedTotal

    val filtered = remember(expenses, selectedStatusFilter) {
        when (selectedStatusFilter) {
            null -> expenses
            RefundableStatus.OUTSTANDING -> expenses.filter { RefundableStatus.isOutstanding(it.status) }
            else -> expenses.filter { it.status == selectedStatusFilter }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Reimbursement Tracker Overview Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reimbursement Tracker",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = if (outstandingExpenses.isEmpty()) {
                                    "All tracked expenses reimbursed"
                                } else {
                                    "Awaiting payout across ${outstandingExpenses.size} open item(s)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = currencyFormat.format(outstandingTotal),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (outstandingTotal > 0.0) ColorWarning else ColorIncome
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReimbursementMiniStat(
                            label = "Pending",
                            amountText = currencyFormat.format(pendingTotal),
                            color = ColorWarning,
                            modifier = Modifier.weight(1f)
                        )
                        ReimbursementMiniStat(
                            label = "Submitted",
                            amountText = currencyFormat.format(submittedTotal),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        ReimbursementMiniStat(
                            label = "Reimbursed",
                            amountText = currencyFormat.format(reimbursedTotal),
                            color = ColorIncome,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (totalTracked > 0.0) {
                        val settledRatio = (reimbursedTotal / totalTracked).toFloat().coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { settledRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = ColorIncome,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }

                    if (onSnapTravelReceipt != null) {
                        FilledTonalButton(
                            onClick = onSnapTravelReceipt,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Snap Travel Receipt")
                        }
                    }
                }
            }
        }

        if (outstandingExpenses.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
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
                                text = "Quick Batch Reconcile",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${batchOpenCount} open • ${currencyFormat.format(batchOpenTotal)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (openTrips.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = selectedBatchTrip == null,
                                    onClick = { selectedBatchTrip = null },
                                    label = { Text("All Open (${outstandingExpenses.size})") }
                                )
                                openTrips.forEach { trip ->
                                    val tripCount = outstandingExpenses.count {
                                        it.tripName.trim().ifBlank { "Work Trip" }.equals(trip, ignoreCase = true)
                                    }
                                    FilterChip(
                                        selected = selectedBatchTrip.equals(trip, ignoreCase = true),
                                        onClick = { selectedBatchTrip = trip },
                                        label = { Text("$trip ($tripCount)") }
                                    )
                                }
                            }
                        } else if (openTrips.size == 1) {
                            Text(
                                text = "Trip: ${openTrips.first()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (batchPendingCount > 0) {
                                OutlinedButton(
                                    onClick = { onBatchMarkSubmitted(selectedBatchTrip) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        "Submit ($batchPendingCount)",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (batchOpenCount > 0) {
                                Button(
                                    onClick = {
                                        onBatchMarkReimbursedClick(selectedBatchTrip, batchOpenCount, batchOpenTotal)
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        "Reimburse ($batchOpenCount)",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onExportTripSummary(selectedBatchTrip) },
                                modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                            ) {
                                Icon(
                                    Icons.Default.IosShare,
                                    contentDescription = "Export Trip CSV",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Unlinked Work-Reimbursable Bank Transactions (Instant Sync)
        if (unlinkedReimbursableTxs.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${unlinkedReimbursableTxs.size} work-tagged bank transaction(s) not in a trip container yet",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        unlinkedReimbursableTxs.take(3).forEach { tx ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = tx.merchant,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${currencyFormat.format(tx.amount)} • ${dateFormat.format(Date(tx.timestampMillis))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onTrackUnlinkedTransaction(tx) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Track Receipt", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedStatusFilter == RefundableStatus.OUTSTANDING,
                    onClick = {
                        onSelectStatusFilter(
                            if (selectedStatusFilter == RefundableStatus.OUTSTANDING) null else RefundableStatus.OUTSTANDING
                        )
                    },
                    label = { Text("Outstanding (${outstandingExpenses.size})") }
                )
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
                            "Add work trip charges here—or toggle \"Refundable Work Expense\" on any transaction—to track receipts and reimbursements.",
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
                val linkedTx = linkedTransactionsByExpenseId[expense.id]
                val effectiveReceiptUri = expense.receiptImageUri ?: linkedTx?.receiptImageUri
                // How many whole days this expense has been waiting (86,400,000 ms = 1 day).
                val daysWaiting = ((System.currentTimeMillis() - expense.expenseDateMillis) / 86_400_000L).coerceAtLeast(0L)

                Card(
                    onClick = { onOpenExpenseDetail(expense) },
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
                                Text(
                                    text = currencyFormat.format(expense.amount),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    )
                                )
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

                        // Direct Receipt & Bank-Link Status Strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (!effectiveReceiptUri.isNullOrBlank()) {
                                    ColorIncome.copy(alpha = 0.12f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (!effectiveReceiptUri.isNullOrBlank()) Icons.Default.Photo else Icons.Default.AddAPhoto,
                                        contentDescription = null,
                                        tint = if (!effectiveReceiptUri.isNullOrBlank()) ColorIncome else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (!effectiveReceiptUri.isNullOrBlank()) "Receipt Attached" else "Attach Receipt",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (!effectiveReceiptUri.isNullOrBlank()) ColorIncome else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = if (linkedTx != null) "Bank Tx Linked" else "No Bank Tx",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }

                            if (!expense.yardNumber.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        text = "Yard #${expense.yardNumber}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            if (RefundableStatus.isOutstanding(expense.status) && daysWaiting > 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = ColorWarning.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = "${daysWaiting}d open",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                                        color = ColorWarning,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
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
                            IconButton(
                                onClick = { onDeleteExpense(expense) },
                                modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Refundable Expense", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Small rounded stat tile used inside the Reimbursement Tracker card for Pending, Submitted, and Reimbursed totals. */
@Composable
private fun ReimbursementMiniStat(
    label: String,
    amountText: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = amountText,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Preset categories shown as filter chips when adding or editing a travel receipt. Safe to customize.
private val TRAVEL_RECEIPT_CATEGORIES = listOf(
    "Gas", "Airfare", "Laundry", "Hotel", "Rental Car", "Meals", "Mileage", "Supplies", "Work Travel"
)

/**
 * Full-featured detail bottom sheet for a single `RefundableExpenseEntity` (`expense`).
 * Supports:
 * - Bidirectional editing (`Edit Receipt & Yard #`): changing Merchant, Amount, Category, Date,
 *   Deployment/Trip Name, Yard #, Conf #, Ticket #, or Notes updates both the travel expense AND
 *   any linked bank transaction so neither falls out of sync.
 * - Camera / Gallery receipt photo capture, OCR scanning, and full-screen tap-to-zoom preview.
 * - Itemized receipt line items (stored on the linked bank transaction).
 * - Linking an existing bank debit or recording a new bank transaction without breaking Cash Buffer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TravelExpenseDetailSheet(
    expense: RefundableExpenseEntity,
    linkedTransaction: Transaction?,
    candidateTransactions: List<Transaction>,
    receiptItems: List<ReceiptItem>,
    isScanning: Boolean,
    currencyFormat: NumberFormat,
    availableTripNames: List<String>,
    availableYardNumbers: List<String>,
    onDismiss: () -> Unit,
    onCopy: (String, String) -> Unit,
    onUpdateDetails: (
        merchant: String,
        amount: Double,
        category: String,
        expenseDateMillis: Long,
        tripName: String,
        yardNumber: String?,
        notes: String?,
        confirmationCode: String?,
        ticketNumber: String?
    ) -> Unit,
    onUpdateStatus: (String) -> Unit,
    onCreateCaptureUri: () -> Pair<File, Uri>,
    onSavePickedUri: suspend (Uri) -> String,
    onAttachReceipt: (String) -> Unit,
    onRemoveReceipt: () -> Unit,
    onAddReceiptItem: (ReceiptItem) -> Unit,
    onUpdateReceiptItem: (ReceiptItem) -> Unit = {},
    onDeleteReceiptItem: (ReceiptItem) -> Unit,
    onLinkTransaction: (Transaction) -> Unit,
    onCreateBankTransaction: () -> Unit,
    onDeleteExpense: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    var showZoomImage by remember { mutableStateOf(false) }
    var showLinkTxDialog by remember { mutableStateOf(false) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var editingReceiptItem by remember { mutableStateOf<ReceiptItem?>(null) }
    // Keep editable field drafts in sync with `expense` whenever a different expense opens or an update arrives.
    var showEditDetails by remember(expense.id) { mutableStateOf(false) }
    var editMerchant by remember(expense.id, expense.merchant) { mutableStateOf(expense.merchant) }
    var editAmountText by remember(expense.id, expense.amount) {
        mutableStateOf(String.format(Locale.US, "%.2f", expense.amount))
    }
    var editCategory by remember(expense.id, expense.category) { mutableStateOf(expense.category) }
    var editExpenseDateMillis by remember(expense.id, expense.expenseDateMillis) {
        mutableStateOf(expense.expenseDateMillis)
    }
    var editTripName by remember(expense.id, expense.tripName) { mutableStateOf(expense.tripName) }
    var editYardNumber by remember(expense.id, expense.yardNumber) { mutableStateOf(expense.yardNumber.orEmpty()) }
    var editConfirmationCode by remember(expense.id, expense.confirmationCode) { mutableStateOf(expense.confirmationCode.orEmpty()) }
    var editTicketNumber by remember(expense.id, expense.ticketNumber) { mutableStateOf(expense.ticketNumber.orEmpty()) }
    var editNotes by remember(expense.id, expense.notes) { mutableStateOf(expense.notes.orEmpty()) }
    var tempCameraUri by remember { mutableStateOf<String?>(null) }

    // Prefer the photo URI on the travel expense, falling back to the linked bank transaction's receipt photo.
    val effectiveReceiptUri = expense.receiptImageUri ?: linkedTransaction?.receiptImageUri

    // Android activity launchers that handle Camera photo capture and Gallery image selection safely.
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val savedUri = tempCameraUri
        if (success && savedUri != null) {
            onAttachReceipt(savedUri)
        }
        tempCameraUri = null
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val persisted = onSavePickedUri(uri)
                onAttachReceipt(persisted)
            }
        }
    }

    fun launchCamera() {
        val (file, contentUri) = onCreateCaptureUri()
        tempCameraUri = file.toURI().toString()
        cameraLauncher.launch(contentUri)
    }

    fun launchGallery() {
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = expense.merchant,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = listOfNotNull(
                            expense.tripName,
                            expense.yardNumber?.let { "Yard #$it" },
                            expense.category,
                            dateFormat.format(Date(expense.expenseDateMillis))
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!expense.notes.isNullOrBlank()) {
                        Text(
                            text = expense.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Surface(
                            onClick = { showEditDetails = !showEditDetails },
                            shape = RoundedCornerShape(8.dp),
                            color = if (!expense.yardNumber.isNullOrBlank()) {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            } else {
                                ColorWarning.copy(alpha = 0.14f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                                Text(
                                    text = if (!expense.yardNumber.isNullOrBlank()) {
                                        "Yard #${expense.yardNumber} • Edit Receipt"
                                    } else {
                                        "Edit Receipt & Yard #"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = currencyFormat.format(expense.amount),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Inline bidirectional edit form: saving pushes changes to both this expense AND its linked bank transaction.
            if (showEditDetails) {
                val parsedEditAmount = editAmountText.toDoubleOrNull()
                val categoryOptions = remember(editCategory) {
                    (TRAVEL_RECEIPT_CATEGORIES + editCategory).filter { it.isNotBlank() }.distinct()
                }
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = editMerchant,
                            onValueChange = { editMerchant = it },
                            label = { Text("Merchant / Vendor") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editAmountText,
                            onValueChange = { editAmountText = it },
                            label = { Text("Amount ($)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Category", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            categoryOptions.forEach { cat ->
                                FilterChip(
                                    selected = editCategory.equals(cat, ignoreCase = true),
                                    onClick = { editCategory = cat },
                                    label = { Text(cat) }
                                )
                            }
                        }
                        ReceiptDatePickerRow(
                            timestampMillis = editExpenseDateMillis,
                            onTimestampChange = { editExpenseDateMillis = it }
                        )
                        OutlinedTextField(
                            value = editTripName,
                            onValueChange = { editTripName = it },
                            label = { Text("Deployment / Trip Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (availableTripNames.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                availableTripNames.forEach { trip ->
                                    FilterChip(
                                        selected = editTripName.trim().equals(trip, ignoreCase = true),
                                        onClick = { editTripName = trip },
                                        label = { Text(trip) }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = editYardNumber,
                            onValueChange = { editYardNumber = it },
                            label = { Text("Yard Number") },
                            placeholder = { Text("Required to expense, e.g. 412") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (availableYardNumbers.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                availableYardNumbers.forEach { yard ->
                                    FilterChip(
                                        selected = editYardNumber.trim().equals(yard, ignoreCase = true),
                                        onClick = { editYardNumber = yard },
                                        label = { Text("Yard #$yard") }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = editConfirmationCode,
                            onValueChange = { editConfirmationCode = it },
                            label = { Text("Confirmation / PNR # (Optional)") },
                            placeholder = { Text("e.g. AA1122") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editTicketNumber,
                            onValueChange = { editTicketNumber = it },
                            label = { Text("Ticket # (Optional)") },
                            placeholder = { Text("e.g. 001234567890") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editNotes,
                            onValueChange = { editNotes = it },
                            label = { Text("Notes (Optional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showEditDetails = false }) { Text("Cancel") }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    onUpdateDetails(
                                        editMerchant.trim().ifBlank { expense.merchant },
                                        maxOf(0.0, parsedEditAmount ?: expense.amount),
                                        editCategory.trim().ifBlank { expense.category },
                                        editExpenseDateMillis,
                                        editTripName.trim().ifBlank { "Work Trip" },
                                        editYardNumber.trim().ifBlank { null },
                                        editNotes.trim().ifBlank { null },
                                        editConfirmationCode.trim().ifBlank { null },
                                        editTicketNumber.trim().ifBlank { null }
                                    )
                                    showEditDetails = false
                                },
                                enabled = editMerchant.isNotBlank() && parsedEditAmount != null && parsedEditAmount >= 0.0
                            ) { Text("Save") }
                        }
                    }
                }
            }

            if (!expense.yardNumber.isNullOrBlank()) {
                CopyableFieldRow(
                    label = "Yard Number",
                    value = expense.yardNumber,
                    onCopy = { onCopy("Yard #", expense.yardNumber) }
                )
            }
            if (!expense.confirmationCode.isNullOrBlank()) {
                CopyableFieldRow(
                    label = "Confirmation / PNR",
                    value = expense.confirmationCode,
                    onCopy = { onCopy("Confirmation", expense.confirmationCode) }
                )
            }
            if (!expense.ticketNumber.isNullOrBlank()) {
                CopyableFieldRow(
                    label = "Ticket Number",
                    value = expense.ticketNumber,
                    onCopy = { onCopy("Ticket #", expense.ticketNumber) }
                )
            }

            // Lifecycle Status Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Reimbursement Status",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        RefundableStatus.PENDING to "Pending",
                        RefundableStatus.SUBMITTED to "Submitted",
                        RefundableStatus.REIMBURSED to "Reimbursed"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = expense.status == code,
                            onClick = { onUpdateStatus(code) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            HorizontalDivider()

            // Receipt Photo & Scanning Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Travel Receipt",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { launchCamera() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Camera", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { launchGallery() },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Gallery", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (isScanning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Scanning receipt line items...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!effectiveReceiptUri.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showZoomImage = true }
                            ) {
                                AsyncImage(
                                    model = effectiveReceiptUri,
                                    contentDescription = "Travel receipt image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Receipt Attached", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text("Tap image to inspect full receipt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { launchCamera() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text("Retake", style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(onClick = { launchGallery() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text("Gallery", style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        onClick = onRemoveReceipt,
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        contentPadding = PaddingValues(horizontal = 4.dp)
                                    ) {
                                        Text("Remove", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                } else if (!isScanning) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No receipt attached yet. Snap a photo or pick from Gallery right here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Itemized Receipt Breakdown
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Itemized Line Items (${receiptItems.size})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    TextButton(
                        onClick = { showAddItemDialog = true },
                        enabled = linkedTransaction != null
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Item")
                    }
                }
                if (linkedTransaction == null) {
                    Text(
                        text = "Link or record a bank transaction below to add itemized line items.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (receiptItems.isNotEmpty()) {
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            receiptItems.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { editingReceiptItem = item }
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = if (item.quantity > 1) "${item.name} (x${item.quantity})" else item.name,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.category.displayName} • Tap to edit",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = currencyFormat.format(item.price),
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        IconButton(
                                            onClick = { editingReceiptItem = item },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit item", modifier = Modifier.size(14.dp))
                                        }
                                        IconButton(
                                            onClick = { onDeleteReceiptItem(item) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Remove item", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Linked Bank Transaction Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Linked Bank Transaction",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                if (linkedTransaction != null) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = ColorIncome.copy(alpha = 0.1f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = linkedTransaction.merchant,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = currencyFormat.format(linkedTransaction.amount),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Text(
                                text = "${linkedTransaction.category} • ${dateFormat.format(Date(linkedTransaction.timestampMillis))} • Status: ${RefundableStatus.displayLabel(linkedTransaction.reimbursementStatus)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showLinkTxDialog = true },
                            enabled = candidateTransactions.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Link Existing Tx")
                        }
                        FilledTonalButton(
                            onClick = onCreateBankTransaction,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AddCard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Record Bank Tx")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDeleteExpense,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete Expense")
                }
                Button(onClick = onDismiss) {
                    Text("Done")
                }
            }
        }
    }

    // Full-screen black lightbox overlay shown when tapping the receipt thumbnail; tap anywhere to close.
    if (showZoomImage && !effectiveReceiptUri.isNullOrBlank()) {
        Dialog(
            onDismissRequest = { showZoomImage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { showZoomImage = false },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = effectiveReceiptUri,
                    contentDescription = "Full size travel receipt",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = { showZoomImage = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
        }
    }

    // Picker popup listing up to 40 recent unlinked bank debits that can be tied to this travel expense.
    if (showLinkTxDialog) {
        AlertDialog(
            onDismissRequest = { showLinkTxDialog = false },
            title = { Text("Link Bank Transaction") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    candidateTransactions.forEach { tx ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onLinkTransaction(tx)
                                    showLinkTxDialog = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(tx.merchant, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${tx.category} • ${dateFormat.format(Date(tx.timestampMillis))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(currencyFormat.format(tx.amount), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showLinkTxDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAddItemDialog) {
        AddReceiptItemDialog(
            transactionId = linkedTransaction?.id ?: expense.linkedTransactionId ?: "",
            onDismiss = { showAddItemDialog = false },
            onAdd = { newItem ->
                onAddReceiptItem(newItem)
                showAddItemDialog = false
            }
        )
    }

    editingReceiptItem?.let { item ->
        EditReceiptItemDialog(
            item = item,
            onDismiss = { editingReceiptItem = null },
            onSave = { updated ->
                onUpdateReceiptItem(updated)
                editingReceiptItem = null
            },
            onDelete = {
                onDeleteReceiptItem(item)
                editingReceiptItem = null
            }
        )
    }
}

/**
 * Tab 3 ("Travel Vault"):
 * Searchable wallet of flights, hotels, car rentals, loyalty/KTN IDs, and Yard # deployments.
 * Pinned cards appear on the Home dashboard widget; tapping any card opens
 * `TravelVaultRecordDetailSheet` with copyable booking codes and receipt-backed deployment expenses.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TravelInfoVaultTab(
    records: List<TravelInfoRecordEntity>,
    vaultExpensesByRecordId: Map<String, List<RefundableExpenseEntity>>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedType: TravelInfoType?,
    onSelectType: (TravelInfoType?) -> Unit,
    listState: LazyListState,
    onRecordClick: (TravelInfoRecordEntity) -> Unit,
    onCopy: (String, String) -> Unit,
    onTogglePin: (TravelInfoRecordEntity) -> Unit,
    onEditRecord: (TravelInfoRecordEntity) -> Unit,
    onDeleteRecord: (TravelInfoRecordEntity) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search airline, yard #, deployment, PNR, KTN...") },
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
                            "Store airlines, yard numbers, ticket numbers, confirmation/PNR codes, hotel bookings, or KTNs. Tap any card to view receipted Gas, Airfare & Laundry expenses.",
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
                val qualifyingExpenses = vaultExpensesByRecordId[rec.id].orEmpty()
                Card(
                    onClick = { onRecordClick(rec) },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        width = if (rec.isPinned) 1.5.dp else 1.dp,
                        color = if (rec.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = rec.title.ifBlank { type.label },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = listOfNotNull(
                                        rec.providerName.takeIf { it.isNotBlank() },
                                        rec.travelDateText.takeIf { it.isNotBlank() },
                                        rec.secondaryDetails.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = { onTogglePin(rec) },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(
                                        imageVector = if (rec.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = if (rec.isPinned) "Unpin from Home" else "Pin to Home",
                                        tint = if (rec.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onEditRecord(rec) },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Info", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { onDeleteRecord(rec) },
                                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Info", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        // Deployment badge plus compact 1-tap copy chips for Conf #, ID/Ticket #, and Yard #.
                        if (!rec.tripName.isNullOrBlank() ||
                            !rec.yardNumber.isNullOrBlank() ||
                            rec.confirmationCode.isNotBlank() ||
                            rec.ticketNumber.isNotBlank()
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                rec.tripName?.takeIf { it.isNotBlank() }?.let { trip ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    ) {
                                        Text(
                                            text = "Deployment: $trip",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                rec.confirmationCode.takeIf { it.isNotBlank() }?.let { conf ->
                                    VaultCopyChip(
                                        label = "Conf: $conf",
                                        onClick = { onCopy("Confirmation", conf) }
                                    )
                                }
                                rec.ticketNumber.takeIf { it.isNotBlank() }?.let { tkt ->
                                    VaultCopyChip(
                                        label = "ID/Tkt: $tkt",
                                        onClick = { onCopy("Ticket / ID", tkt) }
                                    )
                                }
                                rec.yardNumber?.takeIf { it.isNotBlank() }?.let { yard ->
                                    Surface(
                                        onClick = { onCopy("Yard #", yard) },
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "Yard #$yard",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy Yard #",
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(11.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (qualifyingExpenses.isNotEmpty()) {
                                    "${qualifyingExpenses.size} receipted expense(s) (Gas • Airfare • Laundry)"
                                } else {
                                    "Tap for booking codes & receipted expenses"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (qualifyingExpenses.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = "Open deployment details",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Compact 1-tap copyable pill shown on Travel Vault cards for confirmation/ticket/ID numbers. */
@Composable
private fun VaultCopyChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = "Copy $label",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

/** Escapes a single CSV field following RFC-4180 (quotes fields with commas, quotes, or newlines). */
private fun escapeCsvField(value: String): String {
    val needsQuoting = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
    return if (needsQuoting) "\"${value.replace("\"", "\"\"")}\"" else value
}

/** Reusable row showing a label + bold value + one-tap "Copy" button (shared with `TravelVaultRecordSheet.kt`). */
@Composable
internal fun CopyableFieldRow(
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

/**
 * Top-right Travel Rates Editor dialog (opened from the Tune/sliders icon in the TopAppBar).
 * Sets default Daily Per Diem, Business Support Weekly Bonus, CAT Support Weekly Bonus,
 * the weekly bonus growth formula (prorated by days out vs flat), full-bonus target days (1–7),
 * and whether active travel weeks should be included in next paycheck calculations.
 */
@Composable
private fun TravelRatesConfigDialog(
    initial: TravelPayConfig,
    onDismiss: () -> Unit,
    onSave: (Double, Double, Double, TravelBonusMode, Int, Boolean) -> Unit
) {
    var perDiemText by remember { mutableStateOf(initial.dailyPerDiemRate.toString()) }
    var businessBonusText by remember { mutableStateOf(initial.businessSupportWeeklyBonus.toString()) }
    var catBonusText by remember { mutableStateOf(initial.catSupportWeeklyBonus.toString()) }
    var bonusMode by remember { mutableStateOf(initial.bonusMode) }
    var targetDaysText by remember { mutableStateOf(initial.targetDaysForFullBonus.toString()) }
    var includeInCheck by remember { mutableStateOf(initial.includeActiveTravelIncomeInPaycheck) }

    val previewDailyPerDiem = perDiemText.toDoubleOrNull() ?: initial.dailyPerDiemRate

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Travel Pay & Bonus Rates") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Per Diem", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = perDiemText,
                    onValueChange = { perDiemText = it },
                    label = { Text("Daily Per Diem ($/day)") },
                    supportingText = {
                        Text("7-day full week: ${formatCompactCurrency(maxOf(0.0, previewDailyPerDiem) * 7)}")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()

                Text("Business Support Weekly Bonus", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = businessBonusText,
                    onValueChange = { businessBonusText = it },
                    label = { Text("Business Weekly Bonus ($)") },
                    supportingText = { Text("Standard support tier — grows daily as days out increase") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("CAT Support Weekly Bonus", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = catBonusText,
                    onValueChange = { catBonusText = it },
                    label = { Text("CAT Weekly Bonus ($)") },
                    supportingText = { Text("Used on weeks toggled to CAT Support") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()

                Text("Weekly Bonus Growth Formula", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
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
                        label = { Text("Full Bonus Days (1–7)") },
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
                    businessBonusText.toDoubleOrNull() ?: initial.businessSupportWeeklyBonus,
                    catBonusText.toDoubleOrNull() ?: initial.catSupportWeeklyBonus,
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

/**
 * Dialog to log a new travel week or edit an existing week's start date, Support Tier (Business vs CAT),
 * Days Out (0–7), per diem rate, weekly bonus rate, growth formula, optional custom bonus override,
 * trip notes, and In Paycheck / Already Paid Out switches.
 */
@Composable
private fun TravelWeekEditorDialog(
    initialWeek: TravelWeekEntity?,
    defaultConfig: TravelPayConfig,
    paycheckConfig: PaycheckConfig,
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
        notes: String?,
        isCatSupport: Boolean,
        autoIncrementDays: Boolean,
        tripStartDate: LocalDate?
    ) -> Unit
) {
    val today = remember { LocalDate.now() }
    val defaultStart = PaycheckCalculator.defaultTravelWeekStart(paycheckConfig, today)
    var weekStartDate by remember {
        mutableStateOf(
            initialWeek?.let { LocalDate.ofEpochDay(it.weekStartEpochDay) } ?: defaultStart
        )
    }
    var autoIncrementDays by remember {
        mutableStateOf(initialWeek?.autoIncrementDays ?: true)
    }
    var tripStartDate by remember {
        mutableStateOf(
            initialWeek?.tripStartEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today
        )
    }
    var daysOut by remember {
        mutableStateOf(
            if (initialWeek != null) TravelCalculator.resolveEffectiveDaysOut(initialWeek, today) else 1
        )
    }
    var isCatSupport by remember { mutableStateOf(initialWeek?.isCatSupport ?: false) }
    var perDiemText by remember { mutableStateOf((initialWeek?.perDiemDailyRate ?: defaultConfig.dailyPerDiemRate).toString()) }
    var bonusRateText by remember {
        mutableStateOf(
            (initialWeek?.weeklyBonusRate ?: defaultConfig.bonusRateFor(initialWeek?.isCatSupport ?: false)).toString()
        )
    }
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
                    IconButton(onClick = {
                        val nextWeek = weekStartDate.minusWeeks(1)
                        weekStartDate = nextWeek
                        if (initialWeek == null && nextWeek.plusDays(6).isBefore(today)) {
                            autoIncrementDays = false
                        }
                    }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous week")
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Week of ${weekStartDate.format(dtf)}", fontWeight = FontWeight.Bold)
                        Text("Ends ${weekStartDate.plusDays(6).format(dtf)}", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = {
                        val nextWeek = weekStartDate.plusWeeks(1)
                        weekStartDate = nextWeek
                        if (initialWeek == null && !nextWeek.plusDays(6).isBefore(today) && !autoIncrementDays) {
                            autoIncrementDays = true
                            tripStartDate = if (!today.isBefore(nextWeek)) today else nextWeek
                        }
                    }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next week")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Support Tier", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = !isCatSupport,
                            onClick = {
                                isCatSupport = false
                                bonusRateText = defaultConfig.businessSupportWeeklyBonus.toString()
                            },
                            label = { Text("Business (${formatCompactCurrency(defaultConfig.businessSupportWeeklyBonus)})") }
                        )
                        FilterChip(
                            selected = isCatSupport,
                            onClick = {
                                isCatSupport = true
                                bonusRateText = defaultConfig.catSupportWeeklyBonus.toString()
                            },
                            label = { Text("CAT (${formatCompactCurrency(defaultConfig.catSupportWeeklyBonus)})") }
                        )
                    }
                }

                val previewDaysOut = if (autoIncrementDays && !isPaidOut) {
                    if (today.isBefore(tripStartDate)) 0
                    else ((today.toEpochDay() - tripStartDate.toEpochDay()) + 1L).coerceIn(1L, 7L).toInt()
                } else {
                    daysOut
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-increment (+1 day/day)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (autoIncrementDays) "Starts at 1 day out & grows +1 daily for per diem & bonus"
                            else "Manual day count (tapping -/+ locks count)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoIncrementDays,
                        onCheckedChange = { enabled ->
                            autoIncrementDays = enabled
                            if (enabled) {
                                if (initialWeek != null && initialWeek.tripStartEpochDay == null) {
                                    tripStartDate = today.minusDays((maxOf(1, daysOut) - 1).toLong())
                                } else if (today.isBefore(tripStartDate.minusDays(6))) {
                                    tripStartDate = today
                                }
                            }
                        }
                    )
                }

                if (autoIncrementDays) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Day 1 Start Date", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedIconButton(
                                onClick = { tripStartDate = tripStartDate.minusDays(1) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Earlier start", modifier = Modifier.size(16.dp))
                            }
                            Text(
                                text = tripStartDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                            )
                            OutlinedIconButton(
                                onClick = { tripStartDate = tripStartDate.plusDays(1) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Later start", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (autoIncrementDays && !isPaidOut) "Days Out (Auto: $previewDaysOut / 7)" else "Days Out ($daysOut / 7)",
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedIconButton(
                            onClick = {
                                val next = (previewDaysOut - 1).coerceIn(0, 7)
                                daysOut = next
                                autoIncrementDays = false
                            },
                            enabled = previewDaysOut > 0,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        OutlinedIconButton(
                            onClick = {
                                val next = (previewDaysOut + 1).coerceIn(0, 7)
                                daysOut = next
                                autoIncrementDays = false
                            },
                            enabled = previewDaysOut < 7,
                            modifier = Modifier.size(32.dp)
                        ) {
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
                val effectiveDays = if (autoIncrementDays && !isPaidOut) {
                    if (today.isBefore(tripStartDate)) 0
                    else ((today.toEpochDay() - tripStartDate.toEpochDay()) + 1L).coerceIn(1L, 7L).toInt()
                } else {
                    daysOut
                }
                onSave(
                    weekStartDate,
                    effectiveDays,
                    perDiemText.toDoubleOrNull() ?: defaultConfig.dailyPerDiemRate,
                    bonusRateText.toDoubleOrNull() ?: defaultConfig.bonusRateFor(isCatSupport),
                    bonusMode,
                    (targetDaysText.toIntOrNull() ?: defaultConfig.targetDaysForFullBonus).coerceIn(1, 7),
                    customBonusText.trim().toDoubleOrNull(),
                    includeInPaycheck,
                    isPaidOut,
                    notesText.trim().ifBlank { null },
                    isCatSupport,
                    autoIncrementDays,
                    if (autoIncrementDays) tripStartDate else null
                )
            }) { Text("Save Week") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Dialog for adding a new refundable work expense.
 * If you snap or pick a receipt photo before saving, `runOcrPrefill` reads the image and
 * automatically fills in Merchant, Amount, Gas category (if fuel detected), and item count note.
 * Toggle "Also record in Transactions" to keep your bank ledger & Cash Buffer in sync.
 */
@Composable
private fun AddRefundableExpenseDialog(
    availableTripNames: List<String>,
    availableYardNumbers: List<String>,
    onDismiss: () -> Unit,
    onCreateCaptureUri: () -> Pair<File, Uri>,
    onSavePickedUri: suspend (Uri) -> String,
    onScanReceipt: (suspend (String) -> ParsedReceipt)? = null,
    onSave: (String, Double, String, String, String?, String?, String?, String?, Boolean, String?) -> Unit
) {
    var merchant by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Gas") }
    var tripName by remember { mutableStateOf(availableTripNames.firstOrNull().orEmpty()) }
    var yardNumber by remember { mutableStateOf(availableYardNumbers.firstOrNull().orEmpty()) }
    var confirmationCode by remember { mutableStateOf("") }
    var ticketNumber by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var logBankTx by remember { mutableStateOf(true) }
    var receiptUri by remember { mutableStateOf<String?>(null) }
    var tempCameraUri by remember { mutableStateOf<String?>(null) }
    var isScanningLocal by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    fun runOcrPrefill(uriStr: String) {
        if (onScanReceipt == null) return
        coroutineScope.launch {
            isScanningLocal = true
            try {
                val parsed = onScanReceipt(uriStr)
                if (merchant.isBlank() && !parsed.merchant.isNullOrBlank()) {
                    merchant = parsed.merchant
                }
                if (amountText.isBlank() && parsed.totalAmount != null && parsed.totalAmount > 0.0) {
                    amountText = String.format(Locale.US, "%.2f", parsed.totalAmount)
                }
                if (parsed.fuelInfo != null) {
                    category = "Gas"
                }
                if (notes.isBlank() && parsed.items.isNotEmpty()) {
                    notes = "Scanned ${parsed.items.size} receipt item(s)"
                }
            } catch (_: Exception) {
            } finally {
                isScanningLocal = false
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = tempCameraUri
        if (success && uri != null) {
            receiptUri = uri
            runOcrPrefill(uri)
        }
        tempCameraUri = null
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val savedUri = onSavePickedUri(uri)
                receiptUri = savedUri
                runOcrPrefill(savedUri)
            }
        }
    }

    var customExpenseCategories by remember { mutableStateOf(emptyList<String>()) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    val baseCategories = remember {
        listOf("Gas", "Airfare", "Laundry", "Hotel", "Rental Car", "Meals", "Mileage", "Supplies", "Work Travel")
    }
    val categories = remember(customExpenseCategories) {
        (baseCategories + customExpenseCategories).distinct()
    }

    if (showAddCategoryDialog) {
        AddCustomCategoryDialog(
            existingCategoryNames = categories,
            showDiscretionarySwitch = false,
            onDismiss = { showAddCategoryDialog = false },
            onConfirm = { newName, _, _ ->
                if (categories.none { it.equals(newName, ignoreCase = true) }) {
                    customExpenseCategories = customExpenseCategories + newName
                }
                category = newName
                showAddCategoryDialog = false
            }
        )
    }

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
                    AssistChip(
                        onClick = { showAddCategoryDialog = true },
                        label = { Text("+ Custom") }
                    )
                }
                OutlinedTextField(
                    value = tripName,
                    onValueChange = { tripName = it },
                    label = { Text("Deployment / Trip Name") },
                    placeholder = { Text("Work Trip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableTripNames.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTripNames.forEach { t ->
                            FilterChip(
                                selected = tripName.trim().equals(t, ignoreCase = true),
                                onClick = { tripName = t },
                                label = { Text(t) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = yardNumber,
                    onValueChange = { yardNumber = it },
                    label = { Text("Yard Number") },
                    placeholder = { Text("Required to expense, e.g. 412") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableYardNumbers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableYardNumbers.forEach { y ->
                            FilterChip(
                                selected = yardNumber.trim().equals(y, ignoreCase = true),
                                onClick = { yardNumber = y },
                                label = { Text("Yard #$y") }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = confirmationCode,
                    onValueChange = { confirmationCode = it },
                    label = { Text("Confirmation / PNR # (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ticketNumber,
                    onValueChange = { ticketNumber = it },
                    label = { Text("Ticket # (Optional)") },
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val (file, contentUri) = onCreateCaptureUri()
                            tempCameraUri = file.toURI().toString()
                            cameraLauncher.launch(contentUri)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery")
                    }
                }
                if (isScanningLocal) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (receiptUri != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ColorIncome.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Receipt ready to scan & attach", style = MaterialTheme.typography.labelSmall, color = ColorIncome)
                            TextButton(onClick = { receiptUri = null }, contentPadding = PaddingValues(0.dp)) {
                                Text("Remove", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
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
                            yardNumber.trim().ifBlank { null },
                            confirmationCode.trim().ifBlank { null },
                            ticketNumber.trim().ifBlank { null },
                            notes.trim().ifBlank { null },
                            logBankTx,
                            receiptUri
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

/**
 * Dialog for creating or editing a Travel Vault record (Flight, Hotel, Car Rental, Loyalty ID, Other).
 * Assigning a Deployment / Trip Name and Yard # here automatically links matching receipted expenses
 * into this card's detail sheet.
 */
@Composable
private fun TravelInfoEditorDialog(
    initial: TravelInfoRecordEntity?,
    availableTripNames: List<String>,
    availableYardNumbers: List<String>,
    onDismiss: () -> Unit,
    onSave: (TravelInfoType, String, String, String, String, String, String, String?, Boolean, String?, String?) -> Unit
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
    var tripName by remember { mutableStateOf(initial?.tripName.orEmpty()) }
    var yardNumber by remember { mutableStateOf(initial?.yardNumber.orEmpty()) }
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
                    label = {
                        Text(if (recordType == TravelInfoType.LOYALTY_ID) "Expiry / Issued Date (Optional)" else "Dates / Time")
                    },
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
                    value = tripName,
                    onValueChange = { tripName = it },
                    label = { Text("Deployment / Trip Name (Links Vault Receipts)") },
                    placeholder = { Text("e.g. Chicago Deployment") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableTripNames.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTripNames.forEach { t ->
                            FilterChip(
                                selected = tripName.trim().equals(t, ignoreCase = true),
                                onClick = { tripName = t },
                                label = { Text(t) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = yardNumber,
                    onValueChange = { yardNumber = it },
                    label = { Text("Yard Number (Needed to Expense)") },
                    placeholder = { Text("e.g. 412") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableYardNumbers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableYardNumbers.forEach { y ->
                            FilterChip(
                                selected = yardNumber.trim().equals(y, ignoreCase = true),
                                onClick = { yardNumber = y },
                                label = { Text("Yard #$y") }
                            )
                        }
                    }
                }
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
                        isPinned,
                        tripName.trim().ifBlank { null },
                        yardNumber.trim().ifBlank { null }
                    )
                },
                enabled = title.isNotBlank() || providerName.isNotBlank() || ticketNumber.isNotBlank() || confirmationCode.isNotBlank() || yardNumber.isNotBlank()
            ) { Text("Save Info") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Copies `value` onto the Android clipboard and pops up a short `"<label> copied"` Toast message. */
internal fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}

/**
 * Quick dialog shown when tapping "Track Receipt" on a work-tagged bank transaction that doesn't
 * yet belong to a trip container—lets you assign its Deployment/Trip Name and optional Yard #.
 */
@Composable
private fun TrackUnlinkedExpenseDialog(
    transaction: Transaction,
    availableTripNames: List<String>,
    availableYardNumbers: List<String>,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (tripName: String, yardNumber: String?) -> Unit
) {
    var tripName by remember { mutableStateOf(availableTripNames.firstOrNull().orEmpty()) }
    var yardNumber by remember {
        mutableStateOf(transaction.yardNumber ?: availableYardNumbers.firstOrNull().orEmpty())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign to Work Trip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${transaction.merchant} • ${currencyFormat.format(transaction.amount)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                OutlinedTextField(
                    value = tripName,
                    onValueChange = { tripName = it },
                    label = { Text("Deployment / Trip Name") },
                    placeholder = { Text("Work Trip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableTripNames.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTripNames.forEach { t ->
                            FilterChip(
                                selected = tripName.trim().equals(t, ignoreCase = true),
                                onClick = { tripName = t },
                                label = { Text(t) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = yardNumber,
                    onValueChange = { yardNumber = it },
                    label = { Text("Yard Number (Optional)") },
                    placeholder = { Text("e.g. 412") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (availableYardNumbers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableYardNumbers.forEach { y ->
                            FilterChip(
                                selected = yardNumber.trim().equals(y, ignoreCase = true),
                                onClick = { yardNumber = y },
                                label = { Text("Yard #$y") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        tripName.trim().ifBlank { "Work Trip" },
                        yardNumber.trim().ifBlank { null }
                    )
                }
            ) {
                Text("Track Expense")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Formats whole-dollar amounts without `.00` (e.g. `$250` instead of `$250.00`) to keep compact
 * chips and weekly rate badges tidy, while preserving cents whenever they are non-zero.
 */
private fun formatCompactCurrency(amount: Double): String {
    val abs = kotlin.math.abs(amount)
    val rounded = kotlin.math.round(abs)
    return if (kotlin.math.abs(abs - rounded) < 0.005) {
        val sign = if (amount < 0) "-" else ""
        "${sign}$${NumberFormat.getIntegerInstance(Locale.US).format(rounded.toLong())}"
    } else {
        NumberFormat.getCurrencyInstance(Locale.US).format(amount)
    }
}
