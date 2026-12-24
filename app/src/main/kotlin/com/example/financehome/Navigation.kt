/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     This is the "traffic controller" for every screen in FinanceHome. It defines the 5 tabs on
 *     the bottom navigation bar, tracks which tab or full-screen overlay is currently open, and
 *     decides what happens when you press the phone's Back button.
 * (b) How it connects to the rest of the app:
 *     - Launched by MainActivity.kt inside setContent { FinanceHomeTheme { ... } }.
 *     - Creates and shares the Activity-scoped ViewModels (screen data managers) for Dashboard,
 *       Transactions, Debts, Opportunity, Settings, CSV Import, Swipe Categorize, Rules, Onboarding,
 *       and Travel so switching tabs doesn't lose your data or reload from scratch.
 *     - Handles notification deep-links (jumping straight to a tab or opening a transaction's
 *       detail/receipt sheet).
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: inside "enum class MainTab", you can change the visible tab labels
 *       ("Home", "Cash Flow", "Bills & Debt", "Invest", "Settings"), swap their icons, or reorder
 *       the enum entries to change the left-to-right order on the bottom bar.
 *     - Leave alone: the ViewModel wiring, BackHandler logic, LaunchedEffect deep-link code, and
 *       the parameter callbacks passed into each screen unless you are intentionally adding a new screen.
 */
package com.example.financehome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.UpdateCheckResult
import com.example.financehome.ui.cashflow.CashFlowScreen
import com.example.financehome.ui.cashflow.CashFlowScreenTab
import com.example.financehome.ui.categorize.SwipeCategorizeScreen
import com.example.financehome.ui.categorize.SwipeCategorizeViewModel
import com.example.financehome.ui.csvimport.CsvImportScreen
import com.example.financehome.ui.csvimport.CsvImportViewModel
import com.example.financehome.ui.dashboard.DashboardScreen
import com.example.financehome.ui.dashboard.DashboardViewModel
import com.example.financehome.ui.debts.DebtDetailScreen
import com.example.financehome.ui.debts.DebtsScreen
import com.example.financehome.ui.debts.DebtsViewModel
import com.example.financehome.ui.opportunity.OpportunityScreen
import com.example.financehome.ui.opportunity.OpportunityViewModel
import com.example.financehome.ui.settings.ManageRulesScreen
import com.example.financehome.ui.settings.ManageRulesViewModel
import com.example.financehome.ui.settings.SettingsScreen
import com.example.financehome.ui.settings.SettingsViewModel
import com.example.financehome.ui.onboarding.OnboardingMode
import com.example.financehome.ui.onboarding.OnboardingScreen
import com.example.financehome.ui.onboarding.OnboardingViewModel
import com.example.financehome.ui.transactions.AddTransactionScreen
import com.example.financehome.ui.transactions.TransactionDetailSheetHost
import com.example.financehome.ui.transactions.TransactionsUiEvent
import com.example.financehome.ui.transactions.TransactionsViewModel
import com.example.financehome.ui.travel.TravelScreen
import com.example.financehome.ui.travel.TravelViewModel

/**
 * Defines the five tabs shown along the bottom navigation bar.
 *
 * Beginners can safely edit the display text (for example "Home"), swap the Material icon, or
 * reorder these entries to change the order of tabs at the bottom of the screen. Avoid renaming
 * the uppercase enum names (like DASHBOARD or CASH_FLOW) because notifications reference them.
 *
 * @property label Text shown underneath the tab icon.
 * @property selectedIcon Filled icon drawn when this tab is currently active.
 * @property unselectedIcon Outlined icon drawn when this tab is inactive.
 */
enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    CASH_FLOW("Cash Flow", Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
    DEBTS("Bills & Debt", Icons.Filled.CreditCard, Icons.Outlined.CreditCard),
    OPPORTUNITY("Invest", Icons.AutoMirrored.Filled.TrendingUp, Icons.AutoMirrored.Outlined.TrendingUp),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings);

    /** Backward-compatible icon alias returning [selectedIcon]. */
    val icon: ImageVector get() = selectedIcon
}

/**
 * Root navigation composable that manages which screen, tab, or popup sheet is currently visible.
 *
 * @param pendingTransactionId Optional transaction ID passed from a notification to open its detail sheet.
 * @param onClearPendingTransaction Callback to reset [pendingTransactionId] in MainActivity once opened.
 * @param pendingOpenReceiptCapture If true, opens the receipt camera immediately for the deep-linked transaction.
 * @param onClearOpenReceiptCapture Callback to reset [pendingOpenReceiptCapture] once handled.
 * @param initialTabName Optional tab enum name (e.g., "CASH_FLOW") from a notification or widget shortcut.
 * @param onClearInitialTab Callback to reset [initialTabName] once switched.
 * @param modifier Standard Compose layout modifier passed from the caller.
 */
@Composable
fun AppNavigation(
    pendingTransactionId: String? = null,
    onClearPendingTransaction: () -> Unit = {},
    pendingOpenReceiptCapture: Boolean = false,
    onClearOpenReceiptCapture: () -> Unit = {},
    initialTabName: String? = null,
    onClearInitialTab: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // `rememberSaveable` keeps active tab, sub-screen flags, and selected debt ID intact across
    // screen rotations and external intents (like opening the camera app or file picker).
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.DASHBOARD) }
    var showAddTransactionScreen by rememberSaveable { mutableStateOf(false) }
    var addTransactionAsTravel by rememberSaveable { mutableStateOf(false) }
    var selectedDebtDetailId by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackDebtDetail by remember { mutableStateOf<Debt?>(null) }
    var showCsvImportScreen by rememberSaveable { mutableStateOf(false) }
    var showSwipeCategorizeScreen by rememberSaveable { mutableStateOf(false) }
    var showManageRulesScreen by rememberSaveable { mutableStateOf(false) }
    var showTravelScreen by rememberSaveable { mutableStateOf(false) }
    var initialCashFlowTab by rememberSaveable { mutableStateOf(CashFlowScreenTab.CASH_FLOW) }
    var cashFlowTabResetToken by rememberSaveable { mutableIntStateOf(0) }
    // Preserves scroll offsets and sub-screen UI state across overlay screens and tab switches.
    val saveableStateHolder = rememberSaveableStateHolder()

    // Shared ViewModels (scoped to Activity lifecycle)
    // Calling viewModel() here keeps each screen's ViewModel alive while you switch between tabs,
    // and Hilt automatically injects the repositories/DAOs each ViewModel needs.
    val dashboardViewModel: DashboardViewModel = viewModel()
    val transactionsViewModel: TransactionsViewModel = viewModel()
    val debtsViewModel: DebtsViewModel = viewModel()
    val opportunityViewModel: OpportunityViewModel = viewModel()
    val settingsViewModel: SettingsViewModel = viewModel()
    val csvImportViewModel: CsvImportViewModel = viewModel()
    val swipeCategorizeViewModel: SwipeCategorizeViewModel = viewModel()
    val manageRulesViewModel: ManageRulesViewModel = viewModel()
    val onboardingViewModel: OnboardingViewModel = viewModel()
    val travelViewModel: TravelViewModel = viewModel()

    // Tracks whether the first-time setup wizard has been finished.
    var hasCompletedOnboarding by rememberSaveable {
        mutableStateOf(onboardingViewModel.hasCompletedOnboarding())
    }
    var showOnboardingScreen by rememberSaveable { mutableStateOf(false) }

    // collectAsState() subscribes to live StateFlows from the ViewModels so this navigation
    // layer always has up-to-date transactions, bills, debts, and travel trip suggestions.
    val dashboardUiState by dashboardViewModel.uiState.collectAsState()
    val debtsUiState by debtsViewModel.uiState.collectAsState()
    val settingsUiState by settingsViewModel.uiState.collectAsState()
    val transactionsUiState by transactionsViewModel.uiState.collectAsState()
    val allTransactions = transactionsUiState.transactions
    val activeDebtDetail = remember(selectedDebtDetailId, debtsUiState.debts, fallbackDebtDetail) {
        selectedDebtDetailId?.let { id ->
            debtsUiState.debts.firstOrNull { it.id == id } ?: fallbackDebtDetail?.takeIf { it.id == id }
        }
    }
    val overdueUnpaidCount = remember(debtsUiState.billStatuses, debtsUiState.debtStatuses) {
        debtsUiState.billStatuses.count { !it.isPaidThisCycle && it.daysUntilDue < 0 } +
            debtsUiState.debtStatuses.count { !it.isPaidThisCycle && !it.isSettledInFull && it.daysUntilDue < 0 }
    }
    val hasAvailableUpdate = settingsUiState.updateCheckResult is UpdateCheckResult.UpdateAvailable ||
        dashboardUiState.availableUpdate != null
    val travelUiState by travelViewModel.uiState.collectAsState()
    // Build deduplicated lists of existing trip names and yard numbers from unfiltered Travel data
    // so autocomplete suggestions remain complete regardless of active Vault search filters.
    val availableTripNames = remember(travelUiState.refundableExpenses, travelUiState.allInfoRecords) {
        (travelUiState.refundableExpenses.map { it.tripName.trim() } +
            travelUiState.allInfoRecords.mapNotNull { it.tripName?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
    }
    val availableYardNumbers = remember(travelUiState.refundableExpenses, travelUiState.allInfoRecords) {
        (travelUiState.refundableExpenses.mapNotNull { it.yardNumber?.trim() } +
            travelUiState.allInfoRecords.mapNotNull { it.yardNumber?.trim() })
            .filter { it.isNotBlank() }
            .distinct()
    }
    var deepLinkedTransaction by remember { mutableStateOf<Transaction?>(null) }
    var deepLinkedOpenReceiptCapture by remember { mutableStateOf(false) }

    // Helper that closes all full-screen overlays at once (used before jumping to a deep link).
    fun clearSubScreens() {
        showAddTransactionScreen = false
        addTransactionAsTravel = false
        selectedDebtDetailId = null
        fallbackDebtDetail = null
        showCsvImportScreen = false
        showSwipeCategorizeScreen = false
        showManageRulesScreen = false
        showTravelScreen = false
        showOnboardingScreen = false
    }

    // True whenever a full-screen sub-screen or deep-linked detail sheet is sitting on top of the tabs.
    val hasActiveOverlay = hasCompletedOnboarding && (
        deepLinkedTransaction != null ||
            showOnboardingScreen ||
            showAddTransactionScreen ||
            showSwipeCategorizeScreen ||
            showManageRulesScreen ||
            showCsvImportScreen ||
            activeDebtDetail != null ||
            showTravelScreen
        )
    // First BackHandler: intercepts the phone's Back button/gesture whenever an overlay is open.
    // Instead of exiting the entire app, pressing Back cleanly closes whichever overlay is on top.
    BackHandler(enabled = hasActiveOverlay) {
        when {
            deepLinkedTransaction != null -> deepLinkedTransaction = null
            showOnboardingScreen -> showOnboardingScreen = false
            showAddTransactionScreen -> {
                showAddTransactionScreen = false
                addTransactionAsTravel = false
            }
            showSwipeCategorizeScreen -> showSwipeCategorizeScreen = false
            showManageRulesScreen -> showManageRulesScreen = false
            showCsvImportScreen -> showCsvImportScreen = false
            activeDebtDetail != null -> {
                selectedDebtDetailId = null
                fallbackDebtDetail = null
            }
            showTravelScreen -> showTravelScreen = false
        }
    }

    // Second BackHandler: if no overlay is open and the user is on any tab other than Home
    // (DASHBOARD), pressing Back returns them to Home first before a second Back press exits the app.
    BackHandler(enabled = !hasActiveOverlay && hasCompletedOnboarding && selectedTab != MainTab.DASHBOARD) {
        selectedTab = MainTab.DASHBOARD
    }

    // Handle initial tab routing from notifications
    // LaunchedEffect runs whenever initialTabName changes (for example when tapping a notification).
    LaunchedEffect(initialTabName) {
        if (!initialTabName.isNullOrBlank()) {
            val target = MainTab.values().firstOrNull { it.name.equals(initialTabName, ignoreCase = true) }
            if (target != null) {
                clearSubScreens()
                selectedTab = target
                onClearInitialTab()
            }
        }
    }

    // Handle deep link from notification
    // Waits until transactions have loaded, finds the matching transaction ID, and opens its detail sheet.
    LaunchedEffect(pendingTransactionId, pendingOpenReceiptCapture, allTransactions) {
        if (!pendingTransactionId.isNullOrBlank()) {
            val match = allTransactions.firstOrNull { it.id == pendingTransactionId }
            if (match != null) {
                clearSubScreens()
                deepLinkedTransaction = match
                deepLinkedOpenReceiptCapture = pendingOpenReceiptCapture
                onClearPendingTransaction()
                if (pendingOpenReceiptCapture) {
                    onClearOpenReceiptCapture()
                }
            }
        }
    }

    // Overlay full-screen sub-screens if active
    // "when" picks one full-screen view to show: onboarding first, then any open sub-screen,
    // and otherwise ("else") the normal tabbed layout with the bottom navigation bar.
    when {
        !hasCompletedOnboarding -> {
            OnboardingScreen(
                viewModel = onboardingViewModel,
                onFinished = {
                    hasCompletedOnboarding = true
                    showOnboardingScreen = false
                }
            )
        }
        showOnboardingScreen -> {
            OnboardingScreen(
                viewModel = onboardingViewModel,
                onFinished = {
                    showOnboardingScreen = false
                }
            )
        }
        showAddTransactionScreen -> {
            AddTransactionScreen(
                onDismiss = {
                    showAddTransactionScreen = false
                    addTransactionAsTravel = false
                },
                onSaveTransaction = { amount, merchant, category, type, notes, isDiscretionary, receiptUri, receiptItems, noReceiptNeeded, linkedBillId, linkedDebtId, isReimbursable, tripName, yardNumber, feeAmount, timestampMillis, includeInBalance ->
                    // Forward the filled-in form to TransactionsViewModel so it saves to Room and
                    // updates any linked bill, debt, or travel expense.
                    transactionsViewModel.onEvent(
                        TransactionsUiEvent.AddTransactionWithReceipt(
                            amount = amount,
                            merchant = merchant,
                            category = category,
                            type = type,
                            notes = notes,
                            isDiscretionary = isDiscretionary,
                            receiptImageUri = receiptUri,
                            receiptItems = receiptItems,
                            noReceiptNeeded = noReceiptNeeded,
                            linkedBillId = linkedBillId,
                            linkedDebtId = linkedDebtId,
                            isReimbursable = isReimbursable,
                            tripName = tripName,
                            yardNumber = yardNumber,
                            feeAmount = feeAmount,
                            timestampMillis = timestampMillis,
                            includeInBalance = includeInBalance
                        )
                    )
                    addTransactionAsTravel = false
                },
                bills = transactionsUiState.bills,
                debts = transactionsUiState.debts,
                availableCategories = transactionsUiState.availableCategories,
                onAddCustomCategory = { name, icon, defaultIsDiscretionary ->
                    transactionsViewModel.onEvent(
                        TransactionsUiEvent.AddCustomCategory(
                            name = name,
                            icon = icon,
                            defaultIsDiscretionary = defaultIsDiscretionary
                        )
                    )
                },
                initialIsReimbursable = addTransactionAsTravel,
                initialTripName = if (addTransactionAsTravel) availableTripNames.firstOrNull().orEmpty() else "",
                availableTripNames = availableTripNames,
                initialYardNumber = if (addTransactionAsTravel) availableYardNumbers.firstOrNull().orEmpty() else "",
                availableYardNumbers = availableYardNumbers,
                onCreateCaptureUri = { transactionsViewModel.createReceiptCaptureFile() },
                onSavePickedUri = { uri -> transactionsViewModel.savePickedImageToInternalStorage(uri) },
                onScanReceipt = { uriStr -> transactionsViewModel.scanReceiptOnly(uriStr) }
            )
        }
        showSwipeCategorizeScreen -> {
            SwipeCategorizeScreen(
                viewModel = swipeCategorizeViewModel,
                transactionsViewModel = transactionsViewModel,
                onDone = { showSwipeCategorizeScreen = false }
            )
        }
        showManageRulesScreen -> {
            ManageRulesScreen(
                viewModel = manageRulesViewModel,
                onBack = { showManageRulesScreen = false }
            )
        }
        showTravelScreen -> {
            TravelScreen(
                viewModel = travelViewModel,
                onBack = { showTravelScreen = false },
                onSnapTravelReceipt = {
                    addTransactionAsTravel = true
                    showAddTransactionScreen = true
                }
            )
        }
        activeDebtDetail != null -> {
            DebtDetailScreen(
                debt = activeDebtDetail,
                viewModel = debtsViewModel,
                onBack = {
                    selectedDebtDetailId = null
                    fallbackDebtDetail = null
                }
            )
        }
        showCsvImportScreen -> {
            CsvImportScreen(
                viewModel = csvImportViewModel,
                onBack = { showCsvImportScreen = false },
                onGoToTransactions = {
                    showCsvImportScreen = false
                    initialCashFlowTab = CashFlowScreenTab.TRANSACTIONS
                    cashFlowTabResetToken++
                    selectedTab = MainTab.CASH_FLOW
                }
            )
        }
        else -> {
            saveableStateHolder.SaveableStateProvider("main_tabs_scaffold") {
                // Scaffold is Material's standard screen frame: it reserves space for the bottomBar
                // and gives us "innerPadding" so screen content never hides behind the bottom tabs.
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            MainTab.values().forEach { tab ->
                                val isSelected = selectedTab == tab
                                val badgeCount = when (tab) {
                                    MainTab.DASHBOARD -> dashboardUiState.uncategorizedCount
                                    MainTab.CASH_FLOW -> debtsUiState.unrecognizedNotifications.size
                                    MainTab.DEBTS -> overdueUnpaidCount
                                    MainTab.OPPORTUNITY, MainTab.SETTINGS -> 0
                                }
                                val showDot = tab == MainTab.SETTINGS && hasAvailableUpdate
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        if (tab == MainTab.CASH_FLOW) {
                                            initialCashFlowTab = CashFlowScreenTab.CASH_FLOW
                                            cashFlowTabResetToken++
                                        }
                                        selectedTab = tab
                                    },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (badgeCount > 0) {
                                                    Badge {
                                                        Text(if (badgeCount > 99) "99+" else "$badgeCount")
                                                    }
                                                } else if (showDot) {
                                                    Badge()
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    },
                    modifier = modifier
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        // AnimatedContent cross-fades smoothly when switching between the 5 main tabs.
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "MainTabsAnimation"
                        ) { targetTab ->
                            saveableStateHolder.SaveableStateProvider(targetTab.name) {
                                when (targetTab) {
                                    MainTab.DASHBOARD -> DashboardScreen(
                                        viewModel = dashboardViewModel,
                                        onNavigateToAddTransaction = {
                                            addTransactionAsTravel = false
                                            showAddTransactionScreen = true
                                        },
                                        onNavigateToDebts = { selectedTab = MainTab.DEBTS },
                                        onNavigateToSwipeCategorize = { showSwipeCategorizeScreen = true },
                                        onNavigateToCashFlow = { openTransactionsTab ->
                                            initialCashFlowTab = if (openTransactionsTab) CashFlowScreenTab.TRANSACTIONS else CashFlowScreenTab.CASH_FLOW
                                            cashFlowTabResetToken++
                                            selectedTab = MainTab.CASH_FLOW
                                        },
                                        onNavigateToInvest = { selectedTab = MainTab.OPPORTUNITY },
                                        onNavigateToTravel = { showTravelScreen = true },
                                        onNavigateToSnapTravelReceipt = {
                                            addTransactionAsTravel = true
                                            showAddTransactionScreen = true
                                        },
                                        onDrillDownCategory = { category ->
                                            transactionsViewModel.onEvent(
                                                TransactionsUiEvent.ApplyDrillDownFilter(category = category)
                                            )
                                            initialCashFlowTab = CashFlowScreenTab.TRANSACTIONS
                                            cashFlowTabResetToken++
                                            selectedTab = MainTab.CASH_FLOW
                                        },
                                        onDrillDownMerchant = { merchant ->
                                            transactionsViewModel.onEvent(
                                                TransactionsUiEvent.ApplyDrillDownFilter(searchQuery = merchant)
                                            )
                                            initialCashFlowTab = CashFlowScreenTab.TRANSACTIONS
                                            cashFlowTabResetToken++
                                            selectedTab = MainTab.CASH_FLOW
                                        }
                                    )
                                    MainTab.CASH_FLOW -> CashFlowScreen(
                                        viewModel = debtsViewModel,
                                        transactionsViewModel = transactionsViewModel,
                                        onNavigateToAddTransaction = {
                                            addTransactionAsTravel = false
                                            showAddTransactionScreen = true
                                        },
                                        onNavigateToTravel = { showTravelScreen = true },
                                        onNavigateToDebts = { selectedTab = MainTab.DEBTS },
                                        initialTab = initialCashFlowTab,
                                        tabResetToken = cashFlowTabResetToken
                                    )
                                    MainTab.DEBTS -> DebtsScreen(
                                        viewModel = debtsViewModel,
                                        onDebtSelected = { debt ->
                                            selectedDebtDetailId = debt.id
                                            fallbackDebtDetail = debt
                                        }
                                    )
                                    MainTab.OPPORTUNITY -> OpportunityScreen(
                                        viewModel = opportunityViewModel
                                    )
                                    MainTab.SETTINGS -> SettingsScreen(
                                        viewModel = settingsViewModel,
                                        onNavigateToCsvImport = { showCsvImportScreen = true },
                                        onNavigateToManageRules = { showManageRulesScreen = true },
                                        onNavigateToOnboarding = {
                                            onboardingViewModel.setMode(OnboardingMode.PREVIEW_AND_EDIT)
                                            showOnboardingScreen = true
                                        },
                                        onDataReset = {
                                            onboardingViewModel.resetForFreshOnboarding()
                                            hasCompletedOnboarding = false
                                            selectedTab = MainTab.DASHBOARD
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Bottom-sheet host rendered above everything else when a notification deep-links to a transaction.
    TransactionDetailSheetHost(
        transaction = deepLinkedTransaction,
        viewModel = transactionsViewModel,
        initialOpenReceiptCapture = deepLinkedOpenReceiptCapture,
        onClearReceiptCapture = { deepLinkedOpenReceiptCapture = false },
        onDismiss = {
            deepLinkedTransaction = null
            deepLinkedOpenReceiptCapture = false
        },
        onTransactionUpdated = { deepLinkedTransaction = it }
    )
}
