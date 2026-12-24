/**
 * WHAT THIS FILE IS:
 * This is the main "stage" (View) for the Home Dashboard tab. It draws the top header,
 * the Floating Action Button (+), the Bento Grid of Home modules, the optional Charts & Trends
 * sub-screen, and all popup dialogs/sheets (Transaction details, Cash balance reconciliation,
 * Pay Debt, Missing Receipts confirmation, Customize Modules, and App Updates).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads live numbers from `DashboardViewModel.uiState` (via `collectAsState()`).
 * - Uses `HomeModuleType.partitionForBentoGrid(...)` to arrange your active modules into
 *   full-width cards (like `UnifiedMonthlyHeroCard`) and compact 2-column Bento pairs
 *   (from `BentoDashboardTiles.kt` and `DashboardHelperComponents.kt`).
 * - Sends every tap or edit back to `DashboardViewModel.onEvent(DashboardUiEvent)` and uses
 *   navigation callbacks (`onNavigateTo...`) to jump to other app tabs when needed.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe to edit: Button text, `"EEEE, MMM d"` date format, padding/spacing `dp` values,
 *   and dialog wording.
 * - Leave alone: `collectAsState()`, `LaunchedEffect`, `DisposableEffect`, `BackHandler`,
 *   `HomeModuleType.partitionForBentoGrid(...)`, and the drag-to-reorder offset math.
 */
package com.example.financehome.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.domain.HomeBentoRow
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.ui.analytics.AnalyticsScreen
import com.example.financehome.ui.debts.PayDebtDialog
import com.example.financehome.ui.transactions.TransactionDetailSheet
import com.example.financehome.ui.update.UpdateDialog
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Top-level Composable screen for the Home tab.
 *
 * Inputs:
 * - `viewModel`: Supplies live `uiState` and receives `DashboardUiEvent` button taps.
 * - `onNavigateTo...`: Callbacks wired by the app's navigation graph to switch to Add Transaction,
 *   Debts, Swipe Categorize, Cash Flow, Invest, Travel, or the Travel receipt camera.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToAddTransaction: () -> Unit,
    onNavigateToDebts: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onNavigateToCashFlow: (openTransactionsTab: Boolean) -> Unit = {},
    onNavigateToInvest: () -> Unit = {},
    onNavigateToTravel: () -> Unit = {},
    onNavigateToSnapTravelReceipt: () -> Unit = {},
    onDrillDownCategory: ((String) -> Unit)? = null,
    onDrillDownMerchant: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // Subscribe to the ViewModel's StateFlow. Whenever `uiState` emits a new snapshot,
    // Jetpack Compose automatically redraws only the parts of the screen that changed.
    val uiState by viewModel.uiState.collectAsState()

    // Keep analytics view, selected detail sheet, and receipt capture across rotation/camera intents,
    // while transient modal popups/reorder mode reset cleanly on tab change.
    var showAnalyticsView by rememberSaveable { mutableStateOf(false) }
    var selectedTransactionId by rememberSaveable { mutableStateOf<String?>(null) }
    var openReceiptCaptureForSelectedTx by rememberSaveable { mutableStateOf(false) }
    var fallbackTransactionForDetail by remember { mutableStateOf<Transaction?>(null) }
    var showReconcileDialog by remember { mutableStateOf(false) }
    var showCustomizeModulesSheet by remember { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    var payingDebtTarget by remember { mutableStateOf<Pair<Debt, LocalDate?>?>(null) }
    var pendingUnmarkBillConfirm by remember { mutableStateOf<Pair<Bill, LocalDate>?>(null) }
    var pendingUnmarkDebtConfirm by remember { mutableStateOf<Pair<Debt, LocalDate>?>(null) }
    var showConfirmDismissMissingReceipts by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    // Tell the ViewModel when Charts & Trends is open so heavy chart math only runs while viewed.
    LaunchedEffect(showAnalyticsView) {
        viewModel.onEvent(DashboardUiEvent.SetAnalyticsActive(showAnalyticsView))
    }

    // Intercept the phone's hardware/gesture Back button to exit Charts or Reorder mode first
    // instead of immediately leaving the Home tab.
    BackHandler(enabled = showAnalyticsView || isReorderMode) {
        when {
            showAnalyticsView -> showAnalyticsView = false
            isReorderMode -> isReorderMode = false
        }
    }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val todayFormatted = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d")) }

    // Watch Android lifecycle events so returning to the app re-checks notification permissions
    // and checks for app updates (respecting the 15-minute throttle in DashboardViewModel).
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
                viewModel.onEvent(DashboardUiEvent.CheckUpdatesIfDue)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var dismissedNotificationWarning by remember { mutableStateOf(false) }
    val hasNotificationAccess = remember(dismissedNotificationWarning, resumeTick) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val hasPostNotifications = remember(dismissedNotificationWarning, resumeTick) {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // `Scaffold` is Material's standard screen frame that slots in a Floating Action Button (FAB)
    // and passes safe `innerPadding` so content doesn't overlap system bars.
    Scaffold(
        floatingActionButton = {
            if (!showAnalyticsView) {
                if (isReorderMode) {
                    ExtendedFloatingActionButton(
                        onClick = { isReorderMode = false },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(Icons.Default.Check, contentDescription = null) },
                        text = { Text("Done Reordering") }
                    )
                } else {
                    FloatingActionButton(
                        onClick = onNavigateToAddTransaction,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Transaction")
                    }
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        // `Column` stacks the top header bar above the main scrolling content.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                // `Row` places the date title on the left and action buttons on the right.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showAnalyticsView) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { showAnalyticsView = false },
                                modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Home")
                            }
                            Column {
                                Text(
                                    text = "Charts & Trends",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                )
                                Text(
                                    text = "Spending distribution & category breakdown",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Text(
                            text = todayFormatted,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { showAnalyticsView = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.PieChart,
                                    contentDescription = "Charts & Trends",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Charts", style = MaterialTheme.typography.labelMedium)
                            }
                            if (isReorderMode) {
                                Button(
                                    onClick = { isReorderMode = false },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Done Reordering",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Done", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { showCustomizeModulesSheet = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DashboardCustomize,
                                        contentDescription = "Customize Home",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Modules", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }

            // Switch between the full-screen Analytics charts view and the customizable Bento Home grid.
            if (showAnalyticsView) {
                AnalyticsScreen(
                    report = uiState.analyticsReport,
                    onSelectPeriod = { viewModel.onEvent(DashboardUiEvent.SetAnalyticsPeriod(it)) },
                    currencyFormat = currencyFormat,
                    onDrillDownCategory = onDrillDownCategory?.let { callback ->
                        { category ->
                            showAnalyticsView = false
                            callback(category)
                        }
                    },
                    onDrillDownMerchant = onDrillDownMerchant?.let { callback ->
                        { merchant ->
                            showAnalyticsView = false
                            callback(merchant)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                DashboardOverviewModulesList(
                    uiState = uiState,
                    currencyFormat = currencyFormat,
                    isReorderMode = isReorderMode,
                    hasNotificationAccess = hasNotificationAccess,
                    hasPostNotifications = hasPostNotifications,
                    dismissedNotificationWarning = dismissedNotificationWarning,
                    onDismissNotificationWarning = { dismissedNotificationWarning = true },
                    onSetReorderMode = { isReorderMode = it },
                    onOpenCustomizeSheet = { showCustomizeModulesSheet = true },
                    onOpenReconcileDialog = { showReconcileDialog = true },
                    onSelectAnalyticsTab = { showAnalyticsView = true },
                    onSelectTransaction = { tx ->
                        selectedTransactionId = tx.id
                        fallbackTransactionForDetail = tx
                        openReceiptCaptureForSelectedTx = false
                    },
                    onScanTransactionReceipt = { tx ->
                        selectedTransactionId = tx.id
                        fallbackTransactionForDetail = tx
                        openReceiptCaptureForSelectedTx = true
                    },
                    onRequestToggleBillPaid = { bill, date ->
                        if (bill.isPaidForDate(date, LocalDate.now())) {
                            pendingUnmarkBillConfirm = bill to date
                        } else {
                            viewModel.onEvent(DashboardUiEvent.ToggleBillPaid(bill, date))
                        }
                    },
                    onRequestPayDebt = { debt, targetDate ->
                        payingDebtTarget = debt to targetDate
                    },
                    onRequestUnmarkDebt = { debt, targetDate ->
                        pendingUnmarkDebtConfirm = debt to targetDate
                    },
                    onRequestDismissAllMissingReceipts = {
                        showConfirmDismissMissingReceipts = true
                    },
                    onEvent = viewModel::onEvent,
                    onNavigateToAddTransaction = onNavigateToAddTransaction,
                    onNavigateToDebts = onNavigateToDebts,
                    onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                    onNavigateToCashFlow = onNavigateToCashFlow,
                    onNavigateToInvest = onNavigateToInvest,
                    onNavigateToTravel = onNavigateToTravel,
                    onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt,
                    performLongPressHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                )
            }
        }
    }

    // Look up the tapped transaction from the live list so edits/receipt scans refresh immediately
    // inside the detail bottom sheet (`fallbackTransactionForDetail` prevents flicker if clicked
    // right as a list updates).
    val activeTx = selectedTransactionId?.let { id ->
        uiState.allTransactions.firstOrNull { it.id == id }
            ?: fallbackTransactionForDetail?.takeIf { it.id == id }
    }
    if (activeTx != null) {
        val receiptItems by viewModel.getReceiptItems(activeTx.id).collectAsState(initial = emptyList<ReceiptItem>())

        TransactionDetailSheet(
            transaction = activeTx,
            receiptItems = receiptItems,
            isScanning = uiState.isScanningReceipt,
            currencyFormat = currencyFormat,
            bills = uiState.bills,
            debts = uiState.debts,
            availableTripNames = uiState.availableTripNames,
            availableYardNumbers = uiState.availableYardNumbers,
            currentTripName = uiState.tripNameByTransactionId[activeTx.id],
            onDismiss = {
                selectedTransactionId = null
                fallbackTransactionForDetail = null
                openReceiptCaptureForSelectedTx = false
            },
            initialOpenReceiptCapture = openReceiptCaptureForSelectedTx,
            onClearReceiptCapture = { openReceiptCaptureForSelectedTx = false },
            onUpdateCategory = { newCategory ->
                viewModel.onEvent(DashboardUiEvent.UpdateTransactionCategory(activeTx, newCategory))
                fallbackTransactionForDetail = activeTx.copy(category = newCategory)
            },
            onUpdateTransaction = { updatedTx ->
                viewModel.onEvent(DashboardUiEvent.UpdateTransactionDetails(updatedTx))
                fallbackTransactionForDetail = updatedTx
            },
            onToggleDiscretionary = { isDisc ->
                viewModel.onEvent(DashboardUiEvent.ToggleDiscretionary(activeTx, isDisc))
                fallbackTransactionForDetail = activeTx.copy(isDiscretionary = isDisc)
            },
            onToggleReimbursable = { isReimb ->
                viewModel.onEvent(DashboardUiEvent.ToggleReimbursable(activeTx, isReimb))
                fallbackTransactionForDetail = activeTx.copy(
                    isReimbursable = isReimb,
                    reimbursementStatus = if (isReimb) "PENDING" else "NONE",
                    isDiscretionary = if (isReimb) false else activeTx.isDiscretionary
                )
            },
            onSetReimbursementStatus = { status ->
                viewModel.onEvent(DashboardUiEvent.SetReimbursementStatus(activeTx, status))
                fallbackTransactionForDetail = activeTx.copy(
                    isReimbursable = status != "NONE",
                    reimbursementStatus = status,
                    isDiscretionary = if (status != "NONE") false else activeTx.isDiscretionary
                )
            },
            onUpdateTravelMetadata = { tripName, yardNumber ->
                val cleanYard = yardNumber?.trim()?.ifEmpty { null }
                viewModel.onEvent(
                    DashboardUiEvent.UpdateTransactionTravelMetadata(
                        transaction = activeTx,
                        tripName = tripName,
                        yardNumber = cleanYard
                    )
                )
                fallbackTransactionForDetail = activeTx.copy(
                    isReimbursable = true,
                    reimbursementStatus = activeTx.reimbursementStatus.takeIf { it != "NONE" } ?: "PENDING",
                    isDiscretionary = false,
                    yardNumber = cleanYard
                )
            },
            onDelete = {
                viewModel.onEvent(DashboardUiEvent.DeleteTransaction(activeTx))
                selectedTransactionId = null
                fallbackTransactionForDetail = null
            },
            onCreateCaptureUri = { viewModel.createReceiptCaptureFile() },
            onSavePickedUri = { uri -> viewModel.savePickedImageToInternalStorage(uri) },
            onAttachReceipt = { uriStr -> viewModel.onEvent(DashboardUiEvent.AttachReceipt(activeTx.id, uriStr)) },
            onAddItem = { item -> viewModel.onEvent(DashboardUiEvent.AddReceiptItem(item)) },
            onUpdateItem = { item -> viewModel.onEvent(DashboardUiEvent.UpdateReceiptItem(item)) },
            onDeleteItem = { item -> viewModel.onEvent(DashboardUiEvent.DeleteReceiptItem(item)) },
            onRemoveReceipt = { viewModel.onEvent(DashboardUiEvent.RemoveReceipt(activeTx.id)) },
            onToggleNoReceipt = {
                val newNoReceipt = !activeTx.noReceiptNeeded
                viewModel.onEvent(DashboardUiEvent.MarkNoReceiptNeeded(activeTx.id, newNoReceipt))
                fallbackTransactionForDetail = activeTx.copy(noReceiptNeeded = newNoReceipt)
            },
            onLinkToBill = { billId, feeAmount ->
                viewModel.onEvent(DashboardUiEvent.LinkTransactionToBill(activeTx.id, billId, feeAmount))
                fallbackTransactionForDetail = activeTx.copy(
                    linkedBillId = billId,
                    linkedDebtId = null,
                    isDiscretionary = false,
                    noReceiptNeeded = true
                )
            },
            onLinkToDebt = { debtId, amount, feeAmount ->
                viewModel.onEvent(DashboardUiEvent.LinkTransactionToDebt(activeTx.id, debtId, amount, feeAmount))
                fallbackTransactionForDetail = activeTx.copy(
                    linkedDebtId = debtId,
                    linkedBillId = null,
                    isDiscretionary = false,
                    noReceiptNeeded = true
                )
            },
            onUnlinkObligation = {
                viewModel.onEvent(DashboardUiEvent.UnlinkTransactionObligation(activeTx.id))
                fallbackTransactionForDetail = activeTx.copy(linkedBillId = null, linkedDebtId = null)
            }
        )
    }

    // Popup dialogs triggered by temporary UI flags above:
    // 1. In-app update dialog
    if (uiState.showUpdateDialog && uiState.availableUpdate != null) {
        val info = uiState.availableUpdate!!
        UpdateDialog(
            updateInfo = info,
            downloadState = uiState.downloadState,
            onStartDownload = { viewModel.onEvent(DashboardUiEvent.StartDownload(info.downloadUrl)) },
            onCancelDownload = { viewModel.onEvent(DashboardUiEvent.CancelUpdateDownload) },
            onDismiss = { viewModel.onEvent(DashboardUiEvent.DismissUpdateDialog) }
        )
    }

    // 2. Reconcile checking balance dialog
    if (showReconcileDialog) {
        ReconcileCashBalanceDialog(
            currentBalance = uiState.currentCashBalance,
            bufferState = uiState.cashBufferState,
            onDismiss = { showReconcileDialog = false },
            onSave = { newBal ->
                viewModel.onEvent(DashboardUiEvent.UpdateCurrentCashBalance(newBal))
                showReconcileDialog = false
            }
        )
    }

    // 3. Pay Debt dialog (opens when user taps "Pay" on a debt due this check)
    payingDebtTarget?.let { (debt, targetDate) ->
        PayDebtDialog(
            debt = debt,
            currencyFormat = currencyFormat,
            onDismiss = { payingDebtTarget = null },
            onConfirmPayment = { amount, feeAmount ->
                viewModel.onEvent(DashboardUiEvent.PayDebt(debt, amount, targetDate, feeAmount))
                payingDebtTarget = null
            }
        )
    }

    // 3b. Confirmation dialogs before un-marking already-paid bills or debts
    pendingUnmarkBillConfirm?.let { (bill, date) ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkBillConfirm = null },
            title = { Text("Mark Bill as Unpaid?") },
            text = { Text("Mark ${bill.name} unpaid for this cycle? Its linked payment transaction will also be removed.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.onEvent(DashboardUiEvent.ToggleBillPaid(bill, date))
                    pendingUnmarkBillConfirm = null
                }) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkBillConfirm = null }) { Text("Cancel") }
            }
        )
    }

    pendingUnmarkDebtConfirm?.let { (debt, date) ->
        AlertDialog(
            onDismissRequest = { pendingUnmarkDebtConfirm = null },
            title = { Text("Mark Debt as Unpaid?") },
            text = { Text("Mark ${debt.name} unpaid for this cycle? Its linked payment transaction will also be removed.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.onEvent(DashboardUiEvent.ToggleDebtPaid(debt, date))
                    pendingUnmarkDebtConfirm = null
                }) {
                    Text("Mark Unpaid")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnmarkDebtConfirm = null }) { Text("Cancel") }
            }
        )
    }

    // 4. Confirmation dialog before clearing all missing-receipt alerts
    if (showConfirmDismissMissingReceipts) {
        AlertDialog(
            onDismissRequest = { showConfirmDismissMissingReceipts = false },
            title = { Text("Mark All as No Receipt Needed?") },
            text = {
                Text("This clears all ${uiState.transactionsMissingReceipts.size} missing-receipt alerts by marking those purchases as not needing a receipt.")
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.onEvent(DashboardUiEvent.DismissMissingReceiptsBanner(markAllAsNoReceipt = true))
                    showConfirmDismissMissingReceipts = false
                }) {
                    Text("Mark All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDismissMissingReceipts = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // 5. Bottom sheet to add/remove/reorder Home modules or pin Android home-screen widgets
    if (showCustomizeModulesSheet) {
        HomeModulesCustomizeSheet(
            activeModules = uiState.homeModules,
            onAddModule = { viewModel.onEvent(DashboardUiEvent.AddHomeModule(it)) },
            onRemoveModule = { viewModel.onEvent(DashboardUiEvent.RemoveHomeModule(it)) },
            onMoveUp = { viewModel.onEvent(DashboardUiEvent.MoveHomeModuleUp(it)) },
            onMoveDown = { viewModel.onEvent(DashboardUiEvent.MoveHomeModuleDown(it)) },
            onResetDefaults = { viewModel.onEvent(DashboardUiEvent.ResetHomeModules) },
            onDismiss = { showCustomizeModulesSheet = false },
            onStartReorderMode = { isReorderMode = true }
        )
    }
}

/**
 * Renders the scrollable Bento Grid of active Home modules using a `LazyColumn` (which only
 * draws rows currently near the screen for smooth scrolling).
 *
 * In normal mode, `HomeModuleType.partitionForBentoGrid(...)` pairs compact KPI tiles side-by-side
 * in 2-column rows while keeping wide cards (like the Monthly Hero card) full width.
 * In Reorder mode (entered via long-press or the Customize sheet), every module switches to a
 * full-width draggable card with up/down arrows and a hide button.
 */
@Composable
private fun DashboardOverviewModulesList(
    uiState: DashboardUiState,
    currencyFormat: NumberFormat,
    isReorderMode: Boolean,
    hasNotificationAccess: Boolean,
    hasPostNotifications: Boolean,
    dismissedNotificationWarning: Boolean,
    onDismissNotificationWarning: () -> Unit,
    onSetReorderMode: (Boolean) -> Unit,
    onOpenCustomizeSheet: () -> Unit,
    onOpenReconcileDialog: () -> Unit,
    onSelectAnalyticsTab: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    onScanTransactionReceipt: (Transaction) -> Unit,
    onRequestToggleBillPaid: (Bill, LocalDate) -> Unit,
    onRequestPayDebt: (Debt, LocalDate?) -> Unit,
    onRequestUnmarkDebt: (Debt, LocalDate) -> Unit,
    onRequestDismissAllMissingReceipts: () -> Unit,
    onEvent: (DashboardUiEvent) -> Unit,
    onNavigateToAddTransaction: () -> Unit,
    onNavigateToDebts: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onNavigateToCashFlow: (Boolean) -> Unit,
    onNavigateToInvest: () -> Unit,
    onNavigateToTravel: () -> Unit,
    onNavigateToSnapTravelReceipt: () -> Unit,
    performLongPressHaptic: () -> Unit
) {
    val context = LocalContext.current
    // `rememberLazyListState()` tracks scroll position and visible item sizes (needed for drag-reordering).
    val listState = rememberLazyListState()
    var draggedModule by remember { mutableStateOf<HomeModuleType?>(null) }
    var draggedOffsetY by remember { mutableFloatStateOf(0f) }
    var showBillsSheet by remember { mutableStateOf(false) }
    val displayedModules = uiState.homeModules
    // Group active modules into full-width rows and 2-column Bento pairs; `remember(...)` avoids
    // recomputing this layout unless the user's module list changes.
    val bentoRows = remember(displayedModules) {
        HomeModuleType.partitionForBentoGrid(displayedModules)
    }
    val hasActionAlertsModule = displayedModules.contains(HomeModuleType.ACTION_ALERTS)

    // Drill-down modal bottom sheet opened when tapping the "Due This Check" Bento tile.
    if (showBillsSheet) {
        val today = remember { LocalDate.now() }
        PaycheckObligationsSheet(
            state = uiState.billsThisCheck,
            currencyFormat = currencyFormat,
            onToggleBillPaid = onRequestToggleBillPaid,
            onToggleDebtPaid = { debt, date ->
                if (debt.isPaidForDate(date, today)) {
                    onRequestUnmarkDebt(debt, date)
                } else {
                    showBillsSheet = false
                    onRequestPayDebt(debt, date)
                }
            },
            onOpenCashFlow = { onNavigateToCashFlow(false) },
            onDismiss = { showBillsSheet = false }
        )
    }

    // Banner shown at the top while Reorder Mode is active.
    if (isReorderMode) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reorganizing Home Modules",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Drag ≡ handle or tap ↑ ↓ arrows to reorder",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onOpenCustomizeSheet,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Add/Hide", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = {
                            draggedModule = null
                            draggedOffsetY = 0f
                            onSetReorderMode(false)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Done", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    // `LazyColumn` is a vertically scrolling list that only builds items currently on screen.
    // `bottom = 96.dp` leaves space so the floating '+' button never hides the last card.
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Always show the compact alert chips strip (update available, bank notification access,
        // uncategorized count, missing receipts) at the very top if anything needs attention.
        item(key = "compact_alerts") {
            DashboardCompactAlertStrip(
                availableUpdate = uiState.availableUpdate,
                hasNotificationAccess = hasNotificationAccess,
                hasPostNotifications = hasPostNotifications,
                dismissedNotificationWarning = dismissedNotificationWarning,
                uncategorizedCount = if (hasActionAlertsModule) 0 else uiState.uncategorizedCount,
                showMissingReceiptsBanner = uiState.showMissingReceiptsBanner && !hasActionAlertsModule,
                missingReceipts = if (hasActionAlertsModule) emptyList() else uiState.transactionsMissingReceipts,
                context = context,
                onOpenUpdateDialog = { onEvent(DashboardUiEvent.OpenUpdateDialog) },
                onDismissUpdateBanner = { onEvent(DashboardUiEvent.DismissUpdateBanner) },
                onDismissNotificationWarning = onDismissNotificationWarning,
                onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                onInspectMissingReceipt = onSelectTransaction,
                onDismissAllMissingReceipts = onRequestDismissAllMissingReceipts
            )
        }

        if (isReorderMode) {
            // Reorder Mode: show each module as a full-width card with a drag handle and up/down buttons.
            itemsIndexed(
                items = displayedModules,
                key = { _, m -> m.name }
            ) { index, moduleType ->
                val isDraggingThis = draggedModule == moduleType
                ReorderableModuleContainer(
                    moduleType = moduleType,
                    isReorderMode = true,
                    isDragging = isDraggingThis,
                    canMoveUp = index > 0,
                    canMoveDown = index < displayedModules.lastIndex,
                    onEnterReorderMode = {},
                    onMoveUp = { onEvent(DashboardUiEvent.MoveHomeModuleUp(moduleType)) },
                    onMoveDown = { onEvent(DashboardUiEvent.MoveHomeModuleDown(moduleType)) },
                    onRemove = { onEvent(DashboardUiEvent.RemoveHomeModule(moduleType)) },
                    onDragStart = {
                        performLongPressHaptic()
                        draggedModule = moduleType
                        draggedOffsetY = 0f
                    },
                    onDragDelta = { delta ->
                        // Track finger movement vertically; once dragged past half of the neighbor card's
                        // height, swap them in the repository and adjust the offset so the card stays under your finger.
                        draggedOffsetY += delta
                        val visibleItems = listState.layoutInfo.visibleItemsInfo
                        val currentIdx = displayedModules.indexOf(moduleType)
                        val currentItem = visibleItems.firstOrNull { it.key == moduleType.name }
                        if (currentIdx >= 0 && currentItem != null) {
                            val itemSpacingPx = listState.layoutInfo.mainAxisItemSpacing
                            if (draggedOffsetY > 0f && currentIdx < displayedModules.lastIndex) {
                                val nextModule = displayedModules[currentIdx + 1]
                                val nextItem = visibleItems.firstOrNull { it.key == nextModule.name }
                                val threshold = (nextItem?.size ?: currentItem.size) / 2f
                                if (draggedOffsetY > threshold) {
                                    val step = (nextItem?.size ?: currentItem.size) + itemSpacingPx
                                    onEvent(DashboardUiEvent.MoveHomeModule(currentIdx, currentIdx + 1))
                                    draggedOffsetY -= step.toFloat()
                                }
                            } else if (draggedOffsetY < 0f && currentIdx > 0) {
                                val prevModule = displayedModules[currentIdx - 1]
                                val prevItem = visibleItems.firstOrNull { it.key == prevModule.name }
                                val threshold = (prevItem?.size ?: currentItem.size) / 2f
                                if (-draggedOffsetY > threshold) {
                                    val step = (prevItem?.size ?: currentItem.size) + itemSpacingPx
                                    onEvent(DashboardUiEvent.MoveHomeModule(currentIdx, currentIdx - 1))
                                    draggedOffsetY += step.toFloat()
                                }
                            }
                        }
                    },
                    onDragEnd = {
                        draggedModule = null
                        draggedOffsetY = 0f
                    },
                    modifier = Modifier
                        .zIndex(if (isDraggingThis) 1f else 0f)
                        .then(if (!isDraggingThis) Modifier.animateItem() else Modifier)
                        .graphicsLayer {
                            translationY = if (isDraggingThis) draggedOffsetY else 0f
                        }
                ) {
                    DashboardModuleCardContent(
                        moduleType = moduleType,
                        uiState = uiState,
                        currencyFormat = currencyFormat,
                        isWide = true,
                        onOpenBillsSheet = { showBillsSheet = true },
                        onOpenReconcileDialog = onOpenReconcileDialog,
                        onSelectAnalyticsTab = onSelectAnalyticsTab,
                        onSelectTransaction = onSelectTransaction,
                        onScanTransactionReceipt = onScanTransactionReceipt,
                        onRequestToggleBillPaid = onRequestToggleBillPaid,
                        onRequestPayDebt = onRequestPayDebt,
                        onRequestUnmarkDebt = onRequestUnmarkDebt,
                        onRequestDismissAllMissingReceipts = onRequestDismissAllMissingReceipts,
                        onEvent = onEvent,
                        onNavigateToAddTransaction = onNavigateToAddTransaction,
                        onNavigateToDebts = onNavigateToDebts,
                        onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                        onNavigateToCashFlow = onNavigateToCashFlow,
                        onNavigateToInvest = onNavigateToInvest,
                        onNavigateToTravel = onNavigateToTravel,
                        onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt
                    )
                }
            }
        } else {
            // Normal Bento Grid Mode: render full-width rows and 2-column paired rows.
            items(
                items = bentoRows,
                key = { row ->
                    when (row) {
                        is HomeBentoRow.FullRow -> "full_${row.module.name}"
                        is HomeBentoRow.BentoPairRow -> "pair_${row.left.name}_${row.right?.name ?: "solo"}"
                    }
                }
            ) { row ->
                val onLongPressReorder: () -> Unit = {
                    performLongPressHaptic()
                    onSetReorderMode(true)
                }
                when (row) {
                    is HomeBentoRow.FullRow -> {
                        // Full-width module (e.g., Monthly Outlook Hero card or Recent Activity feed).
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .detectModuleLongPress(enabled = true, onLongPress = onLongPressReorder)
                            ) {
                                DashboardModuleCardContent(
                                    moduleType = row.module,
                                    uiState = uiState,
                                    currencyFormat = currencyFormat,
                                    isWide = true,
                                    onOpenBillsSheet = { showBillsSheet = true },
                                    onOpenReconcileDialog = onOpenReconcileDialog,
                                    onSelectAnalyticsTab = onSelectAnalyticsTab,
                                    onSelectTransaction = onSelectTransaction,
                                    onScanTransactionReceipt = onScanTransactionReceipt,
                                    onRequestToggleBillPaid = onRequestToggleBillPaid,
                                    onRequestPayDebt = onRequestPayDebt,
                                    onRequestUnmarkDebt = onRequestUnmarkDebt,
                                    onRequestDismissAllMissingReceipts = onRequestDismissAllMissingReceipts,
                                    onEvent = onEvent,
                                    onNavigateToAddTransaction = onNavigateToAddTransaction,
                                    onNavigateToDebts = onNavigateToDebts,
                                    onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                                    onNavigateToCashFlow = onNavigateToCashFlow,
                                    onNavigateToInvest = onNavigateToInvest,
                                    onNavigateToTravel = onNavigateToTravel,
                                    onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt
                                )
                            }
                            // 1-tap Quick-Action Bar right under the Home Focus Hero (Punch In/Out, Snap Receipt, + Expense)
                            if (row.module == HomeModuleType.MONTHLY_OUTLOOK_HERO && !isReorderMode) {
                                val shiftStatus = com.example.financehome.data.model.ShiftStatus.fromString(
                                    uiState.timeClockState.activeShift?.status
                                )
                                val (punchLabel, punchIcon) = when (shiftStatus) {
                                    com.example.financehome.data.model.ShiftStatus.CLOCKED_OUT -> "Punch In" to Icons.Default.PlayArrow
                                    com.example.financehome.data.model.ShiftStatus.WORKING -> "Lunch" to Icons.Default.Pause
                                    com.example.financehome.data.model.ShiftStatus.ON_LUNCH -> "End Lunch" to Icons.Default.PlayArrow
                                    com.example.financehome.data.model.ShiftStatus.POST_LUNCH -> "Clock Out" to Icons.Default.Stop
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { onEvent(DashboardUiEvent.AdvanceShiftPunch) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(punchIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = punchLabel,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onNavigateToSnapTravelReceipt,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Receipt",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Button(
                                        onClick = onNavigateToAddTransaction,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Expense",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is HomeBentoRow.BentoPairRow -> {
                        // Two compact Bento tiles side-by-side (`Row` with `weight(1f)` splits width 50/50;
                        // `IntrinsicSize.Min` + `fillMaxHeight()` makes both tiles the exact same height).
                        val isPair = row.right != null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .detectModuleLongPress(enabled = true, onLongPress = onLongPressReorder)
                            ) {
                                DashboardModuleCardContent(
                                    moduleType = row.left,
                                    uiState = uiState,
                                    currencyFormat = currencyFormat,
                                    isWide = !isPair,
                                    onOpenBillsSheet = { showBillsSheet = true },
                                    onOpenReconcileDialog = onOpenReconcileDialog,
                                    onSelectAnalyticsTab = onSelectAnalyticsTab,
                                    onSelectTransaction = onSelectTransaction,
                                    onScanTransactionReceipt = onScanTransactionReceipt,
                                    onRequestToggleBillPaid = onRequestToggleBillPaid,
                                    onRequestPayDebt = onRequestPayDebt,
                                    onRequestUnmarkDebt = onRequestUnmarkDebt,
                                    onRequestDismissAllMissingReceipts = onRequestDismissAllMissingReceipts,
                                    onEvent = onEvent,
                                    onNavigateToAddTransaction = onNavigateToAddTransaction,
                                    onNavigateToDebts = onNavigateToDebts,
                                    onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                                    onNavigateToCashFlow = onNavigateToCashFlow,
                                    onNavigateToInvest = onNavigateToInvest,
                                    onNavigateToTravel = onNavigateToTravel,
                                    onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            if (row.right != null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .detectModuleLongPress(enabled = true, onLongPress = onLongPressReorder)
                                ) {
                                    DashboardModuleCardContent(
                                        moduleType = row.right,
                                        uiState = uiState,
                                        currencyFormat = currencyFormat,
                                        isWide = false,
                                        onOpenBillsSheet = { showBillsSheet = true },
                                        onOpenReconcileDialog = onOpenReconcileDialog,
                                        onSelectAnalyticsTab = onSelectAnalyticsTab,
                                        onSelectTransaction = onSelectTransaction,
                                        onScanTransactionReceipt = onScanTransactionReceipt,
                                        onRequestToggleBillPaid = onRequestToggleBillPaid,
                                        onRequestPayDebt = onRequestPayDebt,
                                        onRequestUnmarkDebt = onRequestUnmarkDebt,
                                        onRequestDismissAllMissingReceipts = onRequestDismissAllMissingReceipts,
                                        onEvent = onEvent,
                                        onNavigateToAddTransaction = onNavigateToAddTransaction,
                                        onNavigateToDebts = onNavigateToDebts,
                                        onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                                        onNavigateToCashFlow = onNavigateToCashFlow,
                                        onNavigateToInvest = onNavigateToInvest,
                                        onNavigateToTravel = onNavigateToTravel,
                                        onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom button to open the Customize Home Modules sheet.
        item(key = "customize_home_footer") {
            OutlinedButton(
                onClick = onOpenCustomizeSheet,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.DashboardCustomize, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add or Customize Home Modules")
            }
        }
    }
}

/**
 * Dispatcher switchboard that maps a `HomeModuleType` enum value to its visual card or Bento tile
 * (`UnifiedMonthlyHeroCard`, `BentoDashboardTiles`, or `DashboardHelperComponents`) and wires up
 * its button callbacks to `onEvent` or tab navigation.
 *
 * `isWide` tells compact tiles whether they span the full screen (`true`) or half of a 2-column
 * Bento pair (`false`) so they can show extra details when wide.
 */
@Composable
private fun DashboardModuleCardContent(
    moduleType: HomeModuleType,
    uiState: DashboardUiState,
    currencyFormat: NumberFormat,
    isWide: Boolean,
    onOpenBillsSheet: () -> Unit,
    onOpenReconcileDialog: () -> Unit,
    onSelectAnalyticsTab: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    onScanTransactionReceipt: (Transaction) -> Unit,
    onRequestToggleBillPaid: (Bill, LocalDate) -> Unit,
    onRequestPayDebt: (Debt, LocalDate?) -> Unit,
    onRequestUnmarkDebt: (Debt, LocalDate) -> Unit,
    onRequestDismissAllMissingReceipts: () -> Unit,
    onEvent: (DashboardUiEvent) -> Unit,
    onNavigateToAddTransaction: () -> Unit,
    onNavigateToDebts: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onNavigateToCashFlow: (Boolean) -> Unit,
    onNavigateToInvest: () -> Unit,
    onNavigateToTravel: () -> Unit,
    onNavigateToSnapTravelReceipt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    // If a debt is already marked paid for this due date, confirm before un-marking;
    // otherwise, open the Pay Debt dialog so the user can enter the exact payment amount.
    val handleDebtAction: (Debt, LocalDate) -> Unit = { debt, date ->
        if (debt.isPaidForDate(date, today)) {
            onRequestUnmarkDebt(debt, date)
        } else {
            onRequestPayDebt(debt, date)
        }
    }
    // Render the matching visual card or Bento tile for `moduleType`.
    when (moduleType) {
                    HomeModuleType.MONTHLY_OUTLOOK_HERO -> {
                        UnifiedMonthlyHeroCard(
                            outlook = uiState.monthlyOutlook,
                            currencyFormat = currencyFormat,
                            onPreviousMonth = {
                                if (uiState.monthlyOutlook.monthOffset > 0) {
                                    onEvent(DashboardUiEvent.SelectMonthOffset(uiState.monthlyOutlook.monthOffset - 1))
                                }
                            },
                            onNextMonth = {
                                onEvent(DashboardUiEvent.SelectMonthOffset(uiState.monthlyOutlook.monthOffset + 1))
                            },
                            onResetToCurrentMonth = {
                                onEvent(DashboardUiEvent.SelectMonthOffset(0))
                            },
                            onToggleBillPaid = onRequestToggleBillPaid,
                            onToggleDebtPaid = handleDebtAction,
                            onNavigateToCashFlow = { onNavigateToCashFlow(false) },
                            onReconcileCashBalance = onOpenReconcileDialog,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.ACTION_ALERTS -> {
                        ActionAlertsModuleCard(
                            uncategorizedCount = uiState.uncategorizedCount,
                            showMissingReceiptsBanner = uiState.showMissingReceiptsBanner,
                            missingReceipts = uiState.transactionsMissingReceipts,
                            currencyFormat = currencyFormat,
                            onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                            onDismissAllReceipts = onRequestDismissAllMissingReceipts,
                            onSelectTransaction = onSelectTransaction,
                            onScanTransactionReceipt = onScanTransactionReceipt,
                            onMarkNoReceiptNeeded = { txId -> onEvent(DashboardUiEvent.MarkNoReceiptNeeded(txId)) }
                        )
                    }

                    HomeModuleType.CASH_BUFFER_QUICK -> {
                        CashBufferBentoTile(
                            bufferState = uiState.cashBufferState,
                            currencyFormat = currencyFormat,
                            onReconcile = onOpenReconcileDialog,
                            onAddTransaction = onNavigateToAddTransaction,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.SAFE_TO_SPEND -> {
                        val hasMonthlyHero = uiState.homeModules.contains(HomeModuleType.MONTHLY_OUTLOOK_HERO)
                        SafeToSpendBentoTile(
                            status = uiState.safeToSpendStatus,
                            currencyFormat = currencyFormat,
                            isWide = isWide,
                            cashBufferState = if (hasMonthlyHero) null else uiState.cashBufferState,
                            onReconcileCashBalance = if (hasMonthlyHero) null else onOpenReconcileDialog,
                            onClick = { onNavigateToCashFlow(false) },
                            modifier = modifier
                        )
                    }

                    HomeModuleType.BILLS_THIS_CHECK -> {
                        BillsThisCheckBentoTile(
                            state = uiState.billsThisCheck,
                            currencyFormat = currencyFormat,
                            isWide = isWide,
                            onOpenSheet = onOpenBillsSheet,
                            onToggleBillPaid = onRequestToggleBillPaid,
                            onToggleDebtPaid = handleDebtAction,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.STOCK_PRICES_PORTFOLIO -> {
                        StockWatchlistBentoTile(
                            state = uiState.stockWatchlistState,
                            currencyFormat = currencyFormat,
                            isWide = isWide,
                            onRefresh = { onEvent(DashboardUiEvent.RefreshStockPrices()) },
                            onOpenInvest = onNavigateToInvest,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.PROJECTED_VALUES -> {
                        ProjectedValuesBentoTile(
                            state = uiState.projectedValuesState,
                            currencyFormat = currencyFormat,
                            onOpenInvest = onNavigateToInvest,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.QUICK_STATS_SPEND_DEBT -> {
                        QuickStatsBentoTile(
                            monthlySpend = uiState.monthlySpendTotal,
                            totalDebt = uiState.totalDebt,
                            currencyFormat = currencyFormat,
                            onOpenAnalytics = onSelectAnalyticsTab,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.TOP_CATEGORIES -> {
                        TopCategoriesModule(
                            categoryTotals = uiState.categoryTotals,
                            selectedCategory = uiState.selectedCategory,
                            currencyFormat = currencyFormat,
                            onSelectCategory = { cat -> onEvent(DashboardUiEvent.SelectCategory(cat)) },
                            onOpenAnalytics = onSelectAnalyticsTab
                        )
                    }

                    HomeModuleType.DEBT_PROGRESS -> {
                        DebtFocusBentoTile(
                            debts = uiState.debts,
                            totalDebt = uiState.totalDebt,
                            currencyFormat = currencyFormat,
                            onNavigateToDebts = onNavigateToDebts,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.RECENT_ACTIVITY -> {
                        val displayedRecent = if (uiState.selectedCategory != null) {
                            uiState.filteredTransactions
                        } else {
                            uiState.recentTransactions
                        }
                        RecentActivityBentoSection(
                            recentTransactions = displayedRecent,
                            currencyFormat = currencyFormat,
                            onViewAll = { onNavigateToCashFlow(true) },
                            onSelectTransaction = onSelectTransaction,
                            selectedCategory = uiState.selectedCategory,
                            onClearCategoryFilter = {
                                uiState.selectedCategory?.let { onEvent(DashboardUiEvent.SelectCategory(it)) }
                            },
                            modifier = modifier
                        )
                    }

                    HomeModuleType.WORK_TRAVEL -> {
                        WorkTravelBentoTile(
                            summary = uiState.travelSummary,
                            pinnedInfos = uiState.pinnedTravelInfos,
                            currencyFormat = currencyFormat,
                            isWide = isWide,
                            onOpenTravel = onNavigateToTravel,
                            onSnapReceipt = onNavigateToSnapTravelReceipt,
                            modifier = modifier
                        )
                    }

                    HomeModuleType.WORK_TIME_CLOCK -> {
                        WorkTimeClockBentoTile(
                            state = uiState.timeClockState,
                            isWide = isWide,
                            onPunchShift = { onEvent(DashboardUiEvent.AdvanceShiftPunch) },
                            onOpenCashFlow = { onNavigateToCashFlow(false) },
                            modifier = modifier
                        )
                    }
    }
}
