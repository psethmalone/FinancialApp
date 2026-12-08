package com.example.financehome.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.Transaction
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.domain.HomeViewMode
import com.example.financehome.ui.analytics.AnalyticsScreen
import com.example.financehome.ui.settings.SpendingThresholdDialog
import com.example.financehome.ui.transactions.TransactionDetailSheet
import com.example.financehome.ui.update.UpdateDialog
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class DashboardTab(val label: String, val icon: ImageVector) {
    OVERVIEW("Overview", Icons.Default.Dashboard),
    ANALYTICS("Charts & Trends", Icons.Default.PieChart)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToAddTransaction: () -> Unit,
    onNavigateToDebts: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onNavigateToTransactions: () -> Unit = {},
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
    var showSpendingThresholdDialog by remember { mutableStateOf(false) }
    var showReconcileDialog by remember { mutableStateOf(false) }
    var showCustomizeModulesSheet by remember { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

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
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onEvent(DashboardUiEvent.CheckUpdatesIfDue)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var dismissedNotificationWarning by remember { mutableStateOf(false) }
    val hasNotificationAccess = remember(dismissedNotificationWarning) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val hasPostNotifications = remember(dismissedNotificationWarning) {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    Scaffold(
        floatingActionButton = {
            if (!showAnalyticsView && isReorderMode) {
                ExtendedFloatingActionButton(
                    onClick = { isReorderMode = false },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Default.Check, contentDescription = null) },
                    text = { Text("Done Reordering") }
                )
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
                Spacer(modifier = Modifier.height(6.dp))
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

                if (!showAnalyticsView) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            HomeViewMode.entries.forEach { mode ->
                                val selected = uiState.homeViewMode == mode
                                Surface(
                                    onClick = {
                                        if (isReorderMode) isReorderMode = false
                                        viewModel.onEvent(DashboardUiEvent.SetHomeViewMode(mode))
                                    },
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                                    tonalElevation = if (selected) 2.dp else 0.dp,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(vertical = 7.dp)
                                            .wrapContentWidth(Alignment.CenterHorizontally)
                                    )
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

    if (showSpendingThresholdDialog) {
        SpendingThresholdDialog(
            currentConfig = uiState.spendingAlertConfig,
            onDismiss = { showSpendingThresholdDialog = false },
            onSave = { updated ->
                viewModel.onEvent(DashboardUiEvent.UpdateSpendingAlertConfig(updated))
                showSpendingThresholdDialog = false
            },
            onSendTestAlert = { viewModel.onEvent(DashboardUiEvent.SendTestSpendingAlert) }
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

    if (showCustomizeModulesSheet) {
        HomeModulesCustomizeSheet(
            activeModules = uiState.homeModules,
            onAddModule = { viewModel.onEvent(DashboardUiEvent.AddHomeModule(it)) },
            onRemoveModule = { viewModel.onEvent(DashboardUiEvent.RemoveHomeModule(it)) },
            onMoveUp = { viewModel.onEvent(DashboardUiEvent.MoveHomeModuleUp(it)) },
            onMoveDown = { viewModel.onEvent(DashboardUiEvent.MoveHomeModuleDown(it)) },
            onResetDefaults = { viewModel.onEvent(DashboardUiEvent.ResetHomeModules) },
            onDismiss = { showCustomizeModulesSheet = false }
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
    val isOverviewMode = uiState.homeViewMode == HomeViewMode.OVERVIEW
    val overviewModules = remember {
        listOf(
            HomeModuleType.MONTHLY_OUTLOOK_HERO,
            HomeModuleType.DEBT_PROGRESS,
            HomeModuleType.QUICK_STATS_SPEND_DEBT,
            HomeModuleType.TOP_CATEGORIES,
            HomeModuleType.STOCK_PRICES_PORTFOLIO,
            HomeModuleType.PROJECTED_VALUES
        )
    }
    val displayedModules = if (isOverviewMode) overviewModules else uiState.homeModules

    if (!isOverviewMode && isReorderMode) {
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
        contentPadding = PaddingValues(bottom = if (isReorderMode) 96.dp else 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "compact_alerts_and_quick_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DashboardCompactAlertStrip(
                    availableUpdate = uiState.availableUpdate,
                    hasNotificationAccess = hasNotificationAccess,
                    hasPostNotifications = hasPostNotifications,
                    dismissedNotificationWarning = dismissedNotificationWarning,
                    uncategorizedCount = uiState.uncategorizedCount,
                    showMissingReceiptsBanner = uiState.showMissingReceiptsBanner,
                    missingReceipts = uiState.transactionsMissingReceipts,
                    context = context,
                    onOpenUpdateDialog = { onEvent(DashboardUiEvent.OpenUpdateDialog) },
                    onDismissUpdateBanner = { onEvent(DashboardUiEvent.DismissUpdateBanner) },
                    onDismissNotificationWarning = onDismissNotificationWarning,
                    onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                    onInspectMissingReceipt = onSelectTransaction,
                    onDismissAllMissingReceipts = {
                        onEvent(DashboardUiEvent.DismissMissingReceiptsBanner(markAllAsNoReceipt = true))
                    }
                )
                if (!isOverviewMode) {
                    DashboardQuickActionsStrip(
                        timeClockState = uiState.timeClockState,
                        onAddTransaction = onNavigateToAddTransaction,
                        onSnapReceipt = onNavigateToSnapTravelReceipt,
                        onPunchShift = { onEvent(DashboardUiEvent.AdvanceShiftPunch) }
                    )
                }
            }
        }

        itemsIndexed(
            items = displayedModules,
            key = { _, m -> if (isOverviewMode) "ov_${m.name}" else m.name }
        ) { index, moduleType ->
            if (isOverviewMode) {
                DashboardModuleCardContent(
                    moduleType = moduleType,
                    uiState = uiState,
                    currencyFormat = currencyFormat,
                    onOpenReconcileDialog = onOpenReconcileDialog,
                    onSelectAnalyticsTab = onSelectAnalyticsTab,
                    onSelectTransaction = onSelectTransaction,
                    onEvent = onEvent,
                    onNavigateToAddTransaction = onNavigateToAddTransaction,
                    onNavigateToDebts = onNavigateToDebts,
                    onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                    onNavigateToCashFlow = onNavigateToCashFlow,
                    onNavigateToInvest = onNavigateToInvest,
                    onNavigateToTravel = onNavigateToTravel,
                    onNavigateToSnapTravelReceipt = onNavigateToSnapTravelReceipt
                )
            } else {
                val isDraggingThis = draggedModule == moduleType
                ReorderableModuleContainer(
                    moduleType = moduleType,
                    isReorderMode = isReorderMode,
                    isDragging = isDraggingThis,
                    canMoveUp = index > 0,
                    canMoveDown = index < displayedModules.lastIndex,
                    onEnterReorderMode = {
                        performLongPressHaptic()
                        onSetReorderMode(true)
                    },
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
                        onOpenReconcileDialog = onOpenReconcileDialog,
                        onSelectAnalyticsTab = onSelectAnalyticsTab,
                        onSelectTransaction = onSelectTransaction,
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
        }

        if (!isOverviewMode) {
            item(key = "customize_home_footer") {
                OutlinedButton(
                    onClick = onOpenCustomizeSheet,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.DashboardCustomize, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Add or Customize Daily Modules")
                }
            }
        }
    }
}

@Composable
private fun DashboardModuleCardContent(
    moduleType: HomeModuleType,
    uiState: DashboardUiState,
    currencyFormat: NumberFormat,
    onOpenReconcileDialog: () -> Unit,
    onSelectAnalyticsTab: () -> Unit,
    onSelectTransaction: (Transaction) -> Unit,
    onEvent: (DashboardUiEvent) -> Unit,
    onNavigateToAddTransaction: () -> Unit,
    onNavigateToDebts: () -> Unit,
    onNavigateToSwipeCategorize: () -> Unit,
    onNavigateToCashFlow: (Boolean) -> Unit,
    onNavigateToInvest: () -> Unit,
    onNavigateToTravel: () -> Unit,
    onNavigateToSnapTravelReceipt: () -> Unit
) {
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
                            onToggleDebtPaid = { debt, date -> onEvent(DashboardUiEvent.ToggleDebtPaid(debt, date)) },
                            onNavigateToCashFlow = { onNavigateToCashFlow(false) },
                            onReconcileCashBalance = onOpenReconcileDialog
                        )
                    }

                    HomeModuleType.ACTION_ALERTS -> {
                        ActionAlertsModuleCard(
                            uncategorizedCount = uiState.uncategorizedCount,
                            showMissingReceiptsBanner = uiState.showMissingReceiptsBanner,
                            missingReceipts = uiState.transactionsMissingReceipts,
                            currencyFormat = currencyFormat,
                            onNavigateToSwipeCategorize = onNavigateToSwipeCategorize,
                            onDismissAllReceipts = { onEvent(DashboardUiEvent.DismissMissingReceiptsBanner(markAllAsNoReceipt = true)) },
                            onSelectTransaction = onSelectTransaction,
                            onMarkNoReceiptNeeded = { txId -> onEvent(DashboardUiEvent.MarkNoReceiptNeeded(txId)) }
                        )
                    }

                    HomeModuleType.CASH_BUFFER_QUICK -> {
                        CashBufferQuickCard(
                            bufferState = uiState.cashBufferState,
                            currencyFormat = currencyFormat,
                            onReconcile = onOpenReconcileDialog,
                            onAddTransaction = onNavigateToAddTransaction
                        )
                    }

                    HomeModuleType.SAFE_TO_SPEND -> {
                        SafeToSpendHomeCard(
                            status = uiState.safeToSpendStatus,
                            currencyFormat = currencyFormat,
                            cashBufferState = uiState.cashBufferState,
                            projectedEndOfMonthBalance = uiState.monthlyOutlook.projectedEndOfMonthBalance,
                            onReconcileCashBalance = onOpenReconcileDialog,
                            onClick = { onNavigateToCashFlow(false) }
                        )
                    }

                    HomeModuleType.BILLS_THIS_CHECK -> {
                        BillsThisCheckHomeCard(
                            state = uiState.billsThisCheck,
                            currencyFormat = currencyFormat,
                            onToggleBillPaid = { bill, date -> onEvent(DashboardUiEvent.ToggleBillPaid(bill, date)) },
                            onToggleDebtPaid = { debt, date -> onEvent(DashboardUiEvent.ToggleDebtPaid(debt, date)) },
                            onOpenCashFlow = { onNavigateToCashFlow(false) }
                        )
                    }

                    HomeModuleType.STOCK_PRICES_PORTFOLIO -> {
                        StockWatchlistHomeCard(
                            state = uiState.stockWatchlistState,
                            currencyFormat = currencyFormat,
                            onRefresh = { onEvent(DashboardUiEvent.RefreshStockPrices()) },
                            onAddTicker = { ticker -> onEvent(DashboardUiEvent.AddWatchlistTicker(ticker)) },
                            onOpenInvest = onNavigateToInvest
                        )
                    }

                    HomeModuleType.PROJECTED_VALUES -> {
                        ProjectedValuesHomeCard(
                            state = uiState.projectedValuesState,
                            currencyFormat = currencyFormat,
                            onOpenInvest = onNavigateToInvest
                        )
                    }

                    HomeModuleType.QUICK_STATS_SPEND_DEBT -> {
                        QuickStatsSpendDebtModule(
                            monthlySpend = uiState.monthlySpendTotal,
                            totalDebt = uiState.totalDebt,
                            currencyFormat = currencyFormat,
                            onOpenAnalytics = onSelectAnalyticsTab,
                            onOpenDebts = onNavigateToDebts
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
                        DebtFocusHomeCard(
                            debts = uiState.debts,
                            totalDebt = uiState.totalDebt,
                            currencyFormat = currencyFormat,
                            onNavigateToDebts = onNavigateToDebts
                        )
                    }

                    HomeModuleType.RECENT_ACTIVITY -> {
                        RecentActivityModuleCard(
                            recentTransactions = uiState.recentTransactions,
                            currencyFormat = currencyFormat,
                            onViewAll = { onNavigateToCashFlow(true) },
                            onSelectTransaction = onSelectTransaction
                        )
                    }

                    HomeModuleType.WORK_TRAVEL -> {
                        WorkTravelHomeCard(
                            summary = uiState.travelSummary,
                            pinnedInfos = uiState.pinnedTravelInfos,
                            currencyFormat = currencyFormat,
                            onOpenTravel = onNavigateToTravel,
                            onSnapReceipt = onNavigateToSnapTravelReceipt
                        )
                    }

                    HomeModuleType.WORK_TIME_CLOCK -> {
                        WorkTimeClockHomeCard(
                            state = uiState.timeClockState,
                            onPunchShift = { onEvent(DashboardUiEvent.AdvanceShiftPunch) },
                            onResetActiveShift = { onEvent(DashboardUiEvent.ResetActiveShift) },
                            onOpenCashFlow = { onNavigateToCashFlow(false) }
                        )
                    }
    }
}
