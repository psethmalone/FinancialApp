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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    var showAnalyticsView by remember { mutableStateOf(false) }
    var selectedTransactionId by remember { mutableStateOf<String?>(null) }
    var fallbackTransactionForDetail by remember { mutableStateOf<Transaction?>(null) }
    var showReconcileDialog by remember { mutableStateOf(false) }
    var showCustomizeModulesSheet by remember { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    var payingDebtTarget by remember { mutableStateOf<Pair<Debt, LocalDate?>?>(null) }
    var showConfirmDismissMissingReceipts by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(showAnalyticsView) {
        viewModel.onEvent(DashboardUiEvent.SetAnalyticsActive(showAnalyticsView))
    }

    BackHandler(enabled = showAnalyticsView || isReorderMode) {
        when {
            showAnalyticsView -> showAnalyticsView = false
            isReorderMode -> isReorderMode = false
        }
    }

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val todayFormatted = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d")) }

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
                            IconButton(onClick = { showAnalyticsView = false }) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Back to Home")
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
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { showAnalyticsView = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Default.PieChart,
                                    contentDescription = "Charts & Trends",
                                    tint = MaterialTheme.colorScheme.primary
                                )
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

            if (showAnalyticsView) {
                AnalyticsScreen(
                    report = uiState.analyticsReport,
                    onSelectPeriod = { viewModel.onEvent(DashboardUiEvent.SetAnalyticsPeriod(it)) },
                    currencyFormat = currencyFormat,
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
                    },
                    onRequestPayDebt = { debt, targetDate ->
                        payingDebtTarget = debt to targetDate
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
            onDismiss = {
                selectedTransactionId = null
                fallbackTransactionForDetail = null
            },
            onUpdateCategory = { newCategory ->
                viewModel.onEvent(DashboardUiEvent.UpdateTransactionCategory(activeTx, newCategory))
                selectedTransactionId = null
                fallbackTransactionForDetail = null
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
            onLinkToBill = { billId ->
                viewModel.onEvent(DashboardUiEvent.LinkTransactionToBill(activeTx.id, billId))
                fallbackTransactionForDetail = activeTx.copy(
                    linkedBillId = billId,
                    linkedDebtId = null,
                    isDiscretionary = false,
                    noReceiptNeeded = true
                )
            },
            onLinkToDebt = { debtId, amount ->
                viewModel.onEvent(DashboardUiEvent.LinkTransactionToDebt(activeTx.id, debtId, amount))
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

    if (uiState.showUpdateDialog && uiState.availableUpdate != null) {
        val info = uiState.availableUpdate!!
        UpdateDialog(
            updateInfo = info,
            downloadState = uiState.downloadState,
            onStartDownload = { viewModel.onEvent(DashboardUiEvent.StartDownload(info.downloadUrl)) },
            onDismiss = { viewModel.onEvent(DashboardUiEvent.DismissUpdateDialog) }
        )
    }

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

    payingDebtTarget?.let { (debt, targetDate) ->
        PayDebtDialog(
            debt = debt,
            currencyFormat = currencyFormat,
            onDismiss = { payingDebtTarget = null },
            onConfirmPayment = { amount ->
                viewModel.onEvent(DashboardUiEvent.PayDebt(debt, amount, targetDate))
                payingDebtTarget = null
            }
        )
    }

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
    onRequestPayDebt: (Debt, LocalDate?) -> Unit,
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
    val listState = rememberLazyListState()
    var draggedModule by remember { mutableStateOf<HomeModuleType?>(null) }
    var draggedOffsetY by remember { mutableFloatStateOf(0f) }
    var showBillsSheet by remember { mutableStateOf(false) }
    val displayedModules = uiState.homeModules
    val bentoRows = remember(displayedModules) {
        HomeModuleType.partitionForBentoGrid(displayedModules)
    }
    val hasActionAlertsModule = displayedModules.contains(HomeModuleType.ACTION_ALERTS)

    if (showBillsSheet) {
        val today = remember { LocalDate.now() }
        PaycheckObligationsSheet(
            state = uiState.billsThisCheck,
            currencyFormat = currencyFormat,
            onToggleBillPaid = { bill, date -> onEvent(DashboardUiEvent.ToggleBillPaid(bill, date)) },
            onToggleDebtPaid = { debt, date ->
                if (debt.isPaidForDate(date, today)) {
                    onEvent(DashboardUiEvent.ToggleDebtPaid(debt, date))
                } else {
                    showBillsSheet = false
                    onRequestPayDebt(debt, date)
                }
            },
            onOpenCashFlow = { onNavigateToCashFlow(false) },
            onDismiss = { showBillsSheet = false }
        )
    }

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

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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
                        onRequestPayDebt = onRequestPayDebt,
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
                                onRequestPayDebt = onRequestPayDebt,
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

                    is HomeBentoRow.BentoPairRow -> {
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
                                    onRequestPayDebt = onRequestPayDebt,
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
                                        onRequestPayDebt = onRequestPayDebt,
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
    onRequestPayDebt: (Debt, LocalDate?) -> Unit,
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
    val handleDebtAction: (Debt, LocalDate) -> Unit = { debt, date ->
        if (debt.isPaidForDate(date, today)) {
            onEvent(DashboardUiEvent.ToggleDebtPaid(debt, date))
        } else {
            onRequestPayDebt(debt, date)
        }
    }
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
                            onToggleBillPaid = { bill, date -> onEvent(DashboardUiEvent.ToggleBillPaid(bill, date)) },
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
                            onToggleBillPaid = { bill, date -> onEvent(DashboardUiEvent.ToggleBillPaid(bill, date)) },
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
