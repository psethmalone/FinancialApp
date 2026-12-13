/**
 * What this file is:
 * This is the Jetpack Compose UI for the Invest / Opportunity Cost screen (`OpportunityScreen`).
 * It renders 3 tabs:
 * 1. "Real Portfolio" — tracks stocks/ETFs you actually own (via Fidelity sync or manual entry).
 * 2. "Fake Portfolio ('What If')" — converts your non-essential ("Want") spending into phantom
 *    shares of SPY, QQQ, or another benchmark on the day you spent it, showing what it'd be worth now.
 * 3. "Projections" — simulates 5, 10, 20, and 30 years of compound growth using your real portfolio
 *    plus a simulated monthly contribution.
 *
 * How it connects to the rest of the app:
 * - Collects live `OpportunityUiState` from `OpportunityViewModel` via `collectAsState()`.
 * - Sends user taps/sliders back to the ViewModel via `viewModel.onEvent(OpportunityUiEvent....)`.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to edit: button labels, card corner shapes (`RoundedCornerShape(...)`), spacing (`dp`),
 *   quick-preset amounts `listOf(50.0, 100.0, 200.0, 500.0)`, and slider min/max bounds (`3f..18f`).
 * - Leave alone: `viewModel.onEvent(...)` calls, `LazyColumn` `key = ...` parameters, and state
 *   collection (`collectAsState()`), which keep lists smooth and data synced.
 */
package com.example.financehome.ui.opportunity

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.model.TradeSource
import com.example.financehome.data.repository.HoldingPerformance
import com.example.financehome.data.repository.PortfolioSummary
import com.example.financehome.ui.dashboard.formatTimestamp
import com.example.financehome.ui.theme.financeColors
import com.example.financehome.ui.theme.tabularFigures
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Main entry point for the Invest / Opportunity Cost screen.
 * Displays the 3-tab bar, optional benchmark selector bar on tab 2, and pops open dialogs for
 * adding a custom index fund, logging a trade, or setting a stock position directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpportunityScreen(
    viewModel: OpportunityViewModel,
    modifier: Modifier = Modifier
) {
    // Subscribes to the ViewModel's StateFlow so the screen redraws automatically when data changes.
    val uiState by viewModel.uiState.collectAsState()
    // Saveable tab index preserves the selected tab across configuration changes.
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabTitles = listOf("Portfolio", "What-If", "Projections")

    var showAddTradeDialog by remember { mutableStateOf(false) }
    var showSetHoldingDialog by remember { mutableStateOf(false) }
    var editingHolding by remember { mutableStateOf<PortfolioHolding?>(null) }

    val portfolioHoldings = uiState.portfolioHoldings
    val portfolioSummary = uiState.portfolioSummary
    val portfolioTrades = uiState.portfolioTrades
    val isRefreshingPortfolio = uiState.isRefreshingPortfolio

    val phantomItems = uiState.phantomItems
    val isRefreshingPrices = uiState.isRefreshingPrices
    val totalSpent = uiState.totalSpentOnDiscretionary
    val totalPhantomVal = uiState.totalPhantomValue
    val totalMissedGainLoss = uiState.totalMissedGainLoss
    val monthlyCohorts = uiState.monthlyCohorts

    val assumedReturn = uiState.assumedAnnualReturn
    val simulatedMonthly = uiState.simulatedMonthlyContribution
    val actualMonthlySpend = uiState.thisMonthDiscretionarySpend
    val projections = uiState.projections
    val projectionFunds = uiState.projectionIndexOptions
    val selectedProjectionTicker = uiState.selectedProjectionTicker
    val includePortfolio = uiState.includePortfolioInProjections

    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    var showAddFundDialog by remember { mutableStateOf(false) }
    var newFundTickerText by remember { mutableStateOf("") }
    var newFundReturnText by remember { mutableStateOf("10.0") }

    // `Scaffold` provides standard Material layout slots (here, a floating "+" button on Real Portfolio).
    Scaffold(
        floatingActionButton = {
            if (selectedTabIndex == 0) {
                FloatingActionButton(
                    onClick = { showAddTradeDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Log Trade")
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        // `Column` stacks the tab bar, optional benchmark strip, and active tab vertically.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTabIndex) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = {
                            Text(
                                text = title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            // Benchmark selector for Fake Portfolio ('What If'): horizontal chip strip + refresh icon.
            if (selectedTabIndex == 1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Opportunity Cost Benchmark",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Compares discretionary spending against ${uiState.selectedTicker}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { viewModel.onEvent(OpportunityUiEvent.RefreshPrices) },
                            enabled = !isRefreshingPrices,
                            modifier = Modifier.size(32.dp)
                        ) {
                            if (isRefreshingPrices) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh Market Prices",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        uiState.availableAssets.forEach { asset ->
                            FilterChip(
                                selected = asset.ticker.equals(uiState.selectedTicker, ignoreCase = true),
                                onClick = { viewModel.onEvent(OpportunityUiEvent.SelectTicker(asset.ticker)) },
                                label = { Text(asset.ticker, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)) }
                            )
                        }
                    }
                }
            }

            // Swap which tab body is drawn based on `selectedTabIndex` (0 = Real, 1 = Fake, 2 = Projections).
            when (selectedTabIndex) {
                0 -> RealPortfolioTab(
                    summary = portfolioSummary,
                    holdings = portfolioHoldings,
                    trades = portfolioTrades,
                    isRefreshing = isRefreshingPortfolio,
                    isFidelityPackageMonitored = uiState.isFidelityPackageMonitored,
                    currencyFormat = currencyFormat,
                    onRefresh = { viewModel.onEvent(OpportunityUiEvent.RefreshPortfolioPrices()) },
                    onAddTrade = { showAddTradeDialog = true },
                    onSetHolding = {
                        editingHolding = null
                        showSetHoldingDialog = true
                    },
                    onEditHolding = { holding ->
                        editingHolding = holding
                        showSetHoldingDialog = true
                    },
                    onDeleteHolding = { viewModel.onEvent(OpportunityUiEvent.DeleteHolding(it)) },
                    onDeleteTrade = { viewModel.onEvent(OpportunityUiEvent.DeleteTrade(it)) }
                )
                1 -> RealMarketTrackingTab(
                    ticker = uiState.selectedTicker,
                    items = phantomItems,
                    monthlyCohorts = monthlyCohorts,
                    totalSpent = totalSpent,
                    totalPhantomValue = totalPhantomVal,
                    totalGainLoss = totalMissedGainLoss,
                    currencyFormat = currencyFormat,
                    onRefresh = { viewModel.onEvent(OpportunityUiEvent.RefreshPrices) }
                )
                2 -> LongTermProjectionsTab(
                    portfolioSummary = portfolioSummary,
                    includePortfolio = includePortfolio,
                    onToggleIncludePortfolio = {
                        viewModel.onEvent(OpportunityUiEvent.SetIncludePortfolioInProjections(it))
                    },
                    indexFunds = projectionFunds,
                    selectedIndexTicker = selectedProjectionTicker,
                    onSelectIndexFund = {
                        viewModel.onEvent(OpportunityUiEvent.SelectProjectionIndexFund(it))
                    },
                    onOpenAddCustomFund = {
                        newFundTickerText = ""
                        newFundReturnText = String.format(Locale.US, "%.1f", assumedReturn * 100.0)
                        showAddFundDialog = true
                    },
                    simulatedMonthly = simulatedMonthly,
                    actualMonthlySpend = actualMonthlySpend,
                    assumedReturn = assumedReturn,
                    projections = projections,
                    currencyFormat = currencyFormat,
                    onMonthlyChange = {
                        viewModel.onEvent(OpportunityUiEvent.SetSimulatedMonthlyContribution(it))
                    },
                    onReturnChange = { viewModel.onEvent(OpportunityUiEvent.SetAssumedReturn(it)) },
                    onUseActualSpend = { viewModel.onEvent(OpportunityUiEvent.UseActualSpendForProjection) }
                )
            }
        }
    }

    // Popup dialog for adding a custom index fund symbol and annual return % to Projections.
    if (showAddFundDialog) {
        AlertDialog(
            onDismissRequest = { showAddFundDialog = false },
            title = { Text("Add Index Fund Benchmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter an ETF / Index Fund symbol and expected annual return %:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = newFundTickerText,
                        onValueChange = { newFundTickerText = it.uppercase() },
                        label = { Text("Fund Symbol (e.g. FXAIX, SWPPX, IVV)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newFundReturnText,
                        onValueChange = { newFundReturnText = it },
                        label = { Text("Expected Annual Return (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFundTickerText.isNotBlank()) {
                            val pct = newFundReturnText.toDoubleOrNull() ?: 10.0
                            viewModel.onEvent(
                                OpportunityUiEvent.AddCustomProjectionIndexFund(
                                    newFundTickerText.trim(),
                                    pct
                                )
                            )
                        }
                        showAddFundDialog = false
                    }
                ) {
                    Text("Use Fund")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddFundDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAddTradeDialog) {
        AddTradeDialog(
            currencyFormat = currencyFormat,
            onDismiss = { showAddTradeDialog = false },
            onConfirm = { ticker, action, shares, price, notes ->
                viewModel.onEvent(OpportunityUiEvent.AddManualTrade(ticker, action, shares, price, notes))
                showAddTradeDialog = false
            }
        )
    }

    if (showSetHoldingDialog) {
        SetHoldingDialog(
            initialHolding = editingHolding,
            currencyFormat = currencyFormat,
            onDismiss = {
                showSetHoldingDialog = false
                editingHolding = null
            },
            onConfirm = { ticker, shares, avgCost ->
                viewModel.onEvent(OpportunityUiEvent.SetManualHolding(ticker, shares, avgCost))
                showSetHoldingDialog = false
                editingHolding = null
            }
        )
    }
}

/**
 * Tab 1 ("Real Portfolio"):
 * Shows the Fidelity auto-sync status banner, total portfolio market value & P&L hero card,
 * buttons to log a trade or set a position manually, the list of current holdings, and up to
 * the 20 most recent BUY/SELL trade records.
 */
@Composable
fun RealPortfolioTab(
    summary: PortfolioSummary,
    holdings: List<HoldingPerformance>,
    trades: List<PortfolioTrade>,
    isRefreshing: Boolean,
    isFidelityPackageMonitored: Boolean = true,
    currencyFormat: NumberFormat,
    onRefresh: () -> Unit,
    onAddTrade: () -> Unit,
    onSetHolding: () -> Unit,
    onEditHolding: (PortfolioHolding) -> Unit = {},
    onDeleteHolding: (PortfolioHolding) -> Unit,
    onDeleteTrade: (PortfolioTrade) -> Unit
) {
    val semColors = MaterialTheme.financeColors
    val isPositive = summary.totalGainLoss >= 0.0
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Check Notification Access live and refresh whenever the user returns from Android Settings.
    var hasNotificationAccess by remember {
        mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess =
                    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // `LazyColumn` is a scrollable vertical list that only draws cards currently visible on screen.
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Fidelity Integration Status Banner (reflects Android listener permission + Fidelity package filter).
        item {
            val statusReady = hasNotificationAccess && isFidelityPackageMonitored
            val bannerContainer = when {
                !hasNotificationAccess -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                !isFidelityPackageMonitored -> semColors.warning.copy(alpha = 0.16f)
                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            }
            val bannerIcon = when {
                !hasNotificationAccess -> Icons.Default.NotificationsOff
                !isFidelityPackageMonitored -> Icons.Default.NotificationsPaused
                else -> Icons.Default.NotificationsActive
            }
            val bannerIconTint = when {
                !hasNotificationAccess -> MaterialTheme.colorScheme.error
                !isFidelityPackageMonitored -> semColors.warning
                else -> semColors.income
            }
            val bannerTitle = when {
                !hasNotificationAccess -> "Notification Access Off"
                !isFidelityPackageMonitored -> "Fidelity Filter Disabled"
                else -> "Fidelity Auto-Sync Ready"
            }
            val bannerBody = when {
                !hasNotificationAccess ->
                    "Enable Android Notification Access so Fidelity trade confirmations automatically sync into your portfolio."
                !isFidelityPackageMonitored ->
                    "Notification Access is on, but Fidelity (com.fidelity.android) is disabled in Settings > Monitored Apps & SMS Rules."
                else ->
                    "Stock purchases & sales received via Fidelity notifications are automatically parsed and recorded into your portfolio."
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = bannerContainer),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        bannerIcon,
                        contentDescription = null,
                        tint = bannerIconTint,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bannerTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = bannerBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!hasNotificationAccess) {
                        Button(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        // Summary Hero Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isPositive)
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    else
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Total Portfolio Value",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${summary.holdingsCount} ${if (summary.holdingsCount == 1) "Holding" else "Holdings"}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = onRefresh,
                                enabled = !isRefreshing,
                                modifier = Modifier.size(32.dp)
                            ) {
                                if (isRefreshing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "Refresh Portfolio Prices",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = currencyFormat.format(summary.totalMarketValue),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp
                        ).tabularFigures()
                    )

                    Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Cost Basis (Invested)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currencyFormat.format(summary.totalCostBasis),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabularFigures()
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Total Return / P&L",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val sign = if (isPositive) "+" else ""
                            Text(
                                text = "$sign${currencyFormat.format(summary.totalGainLoss)} (${String.format(Locale.US, "%+.2f", summary.totalGainLossPercent)}%)",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPositive) semColors.income else semColors.expense
                                ).tabularFigures()
                            )
                        }
                    }

                    // Action buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onAddTrade,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Log Trade")
                        }

                        OutlinedButton(
                            onClick = onSetHolding,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Set Position")
                        }
                    }
                }
            }
        }

        // Holdings Section Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Current Holdings",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                if (isRefreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }
        }

        if (holdings.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.TrendingUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No stock positions tracked yet",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "When Fidelity sends an order execution notification (e.g. Bought 2 VOO @ \$485), it will be added here automatically.\n\nYou can also tap 'Log Trade' or 'Set Position' above to enter positions manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(holdings, key = { it.holding.ticker }) { item ->
                PortfolioHoldingCard(
                    perf = item,
                    currencyFormat = currencyFormat,
                    onEdit = { onEditHolding(item.holding) },
                    onDelete = { onDeleteHolding(item.holding) }
                )
            }
        }

        // Recent Trades Section
        if (trades.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Trades & Ingestion History",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            items(trades.take(20), key = { it.id }) { trade ->
                PortfolioTradeItem(
                    trade = trade,
                    currencyFormat = currencyFormat,
                    onDelete = { onDeleteTrade(trade) }
                )
            }
        }
    }
}

/**
 * Card for a single real stock/ETF position (`perf`).
 * Shows ticker, share count, current market value, gain/loss ($ and %), plus a bottom row
 * comparing Current Price, Average Cost Basis, and Total Invested. Tapping opens the edit dialog.
 */
@Composable
fun PortfolioHoldingCard(
    perf: HoldingPerformance,
    currencyFormat: NumberFormat,
    onEdit: () -> Unit = {},
    onDelete: () -> Unit
) {
    val semColors = MaterialTheme.financeColors
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isGain = perf.totalGainLoss >= 0.0
    // Format whole share counts cleanly (e.g. "2" instead of "2.0000"), while keeping fractional shares up to 4 decimals.
    val sharesStr = if (perf.holding.totalShares % 1.0 == 0.0) {
        perf.holding.totalShares.toLong().toString()
    } else {
        String.format(Locale.US, "%.4f", perf.holding.totalShares).trimEnd('0').trimEnd('.')
    }

    Card(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = perf.holding.ticker,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = "$sharesStr shs",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = currencyFormat.format(perf.currentMarketValue),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold).tabularFigures()
                        )
                        val sign = if (isGain) "+" else ""
                        Text(
                            text = "$sign${currencyFormat.format(perf.totalGainLoss)} (${String.format(Locale.US, "%+.2f", perf.totalGainLossPercent)}%)",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (isGain) semColors.income else semColors.expense
                            ).tabularFigures()
                        )
                    }

                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit ${perf.holding.ticker}",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete Holding",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Divider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Current Price",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(perf.currentPrice),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold).tabularFigures()
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Avg Cost Basis",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(perf.holding.averageBuyPrice),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold).tabularFigures()
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Total Invested",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(perf.holding.totalCostBasis),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold).tabularFigures()
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${perf.holding.ticker}?") },
            text = { Text("Are you sure you want to remove this position? Trade history will remain intact.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Compact row representing one recorded BUY or SELL trade (`trade`).
 * Highlights whether it came from automatic Fidelity notification parsing ("Fidelity Sync") or manual entry.
 */
@Composable
fun PortfolioTradeItem(
    trade: PortfolioTrade,
    currencyFormat: NumberFormat,
    onDelete: () -> Unit
) {
    val semColors = MaterialTheme.financeColors
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isBuy = trade.action == TradeAction.BUY
    val sharesStr = if (trade.shares % 1.0 == 0.0) {
        trade.shares.toLong().toString()
    } else {
        String.format(Locale.US, "%.4f", trade.shares).trimEnd('0').trimEnd('.')
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isBuy) semColors.income.copy(alpha = 0.15f) else semColors.expense.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = trade.action.name,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (isBuy) semColors.income else semColors.expense
                    )
                }

                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = trade.ticker,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "$sharesStr @ ${currencyFormat.format(trade.pricePerShare)}",
                            style = MaterialTheme.typography.bodySmall.tabularFigures(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formatTimestamp(trade.timestampMillis),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (trade.source == TradeSource.NOTIFICATION) {
                            Text(
                                text = "• Fidelity Sync",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = currencyFormat.format(trade.totalAmount),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabularFigures()
                )
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.sizeIn(minWidth = 40.dp, minHeight = 40.dp)
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Delete Trade",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Trade Record?") },
            text = { Text("Are you sure you want to delete this ${trade.action.name} trade for ${trade.ticker}?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Modal popup dialog for manually logging a BUY or SELL stock trade.
 * Automatically calculates `Total Order Amount = shares * price` and disables Save until valid.
 */
@Composable
fun AddTradeDialog(
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (ticker: String, action: TradeAction, shares: Double, price: Double, notes: String?) -> Unit
) {
    val semColors = MaterialTheme.financeColors
    var ticker by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(TradeAction.BUY) }
    var sharesText by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var notesText by remember { mutableStateOf("") }

    val shares = sharesText.toDoubleOrNull()
    val price = priceText.toDoubleOrNull()
    val total = if (shares != null && price != null) shares * price else 0.0
    val isValid = ticker.isNotBlank() && shares != null && shares > 0.0 && price != null && price >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Investment Trade") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = action == TradeAction.BUY,
                        onClick = { action = TradeAction.BUY },
                        label = { Text("BUY") },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = semColors.income.copy(alpha = 0.2f),
                            selectedLabelColor = semColors.income
                        )
                    )
                    FilterChip(
                        selected = action == TradeAction.SELL,
                        onClick = { action = TradeAction.SELL },
                        label = { Text("SELL") },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = semColors.expense.copy(alpha = 0.2f),
                            selectedLabelColor = semColors.expense
                        )
                    )
                }

                OutlinedTextField(
                    value = ticker,
                    onValueChange = { ticker = it.uppercase().trim() },
                    label = { Text("Ticker (e.g. VOO, AAPL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = sharesText,
                    onValueChange = { sharesText = it },
                    label = { Text("Number of Shares") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Price Per Share ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (total > 0.0) {
                    Text(
                        text = "Total Order Amount: ${currencyFormat.format(total)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid && shares != null && price != null) {
                        onConfirm(ticker, action, shares, price, notesText.ifBlank { null })
                    }
                },
                enabled = isValid
            ) {
                Text("Save Trade")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Modal popup dialog for directly setting or overwriting a holding's total shares and average cost basis
 * (or editing an existing holding when `initialHolding` is provided).
 */
@Composable
fun SetHoldingDialog(
    initialHolding: PortfolioHolding? = null,
    currencyFormat: NumberFormat,
    onDismiss: () -> Unit,
    onConfirm: (ticker: String, totalShares: Double, averageCost: Double) -> Unit
) {
    var ticker by remember(initialHolding) { mutableStateOf(initialHolding?.ticker.orEmpty()) }
    var sharesText by remember(initialHolding) {
        mutableStateOf(
            initialHolding?.totalShares?.let { sharesVal ->
                if (sharesVal % 1.0 == 0.0) sharesVal.toLong().toString()
                else String.format(Locale.US, "%.4f", sharesVal).trimEnd('0').trimEnd('.')
            }.orEmpty()
        )
    }
    var avgCostText by remember(initialHolding) {
        mutableStateOf(
            initialHolding?.averageBuyPrice?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        )
    }

    val shares = sharesText.toDoubleOrNull()
    val avgCost = avgCostText.toDoubleOrNull()
    val totalInvested = if (shares != null && avgCost != null) shares * avgCost else 0.0
    val isValid = ticker.isNotBlank() && shares != null && shares > 0.0 && avgCost != null && avgCost >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialHolding != null) "Edit ${initialHolding.ticker} Position" else "Set Direct Position") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Quickly define or overwrite your current holding balance and cost basis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = ticker,
                    onValueChange = { ticker = it.uppercase().trim() },
                    label = { Text("Ticker (e.g. VOO, AAPL)") },
                    enabled = initialHolding == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = sharesText,
                    onValueChange = { sharesText = it },
                    label = { Text("Total Shares Owned") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = avgCostText,
                    onValueChange = { avgCostText = it },
                    label = { Text("Average Buy Price Per Share ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (totalInvested > 0.0) {
                    Text(
                        text = "Total Cost Basis: ${currencyFormat.format(totalInvested)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isValid && shares != null && avgCost != null) {
                        onConfirm(ticker, shares, avgCost)
                    }
                },
                enabled = isValid
            ) {
                Text(if (initialHolding != null) "Save Position" else "Set Position")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Tab 2 ("Fake Portfolio ('What If')"):
 * Displays the opportunity cost of your non-essential ("Want") spending if it had been invested
 * into `ticker` (e.g., SPY or QQQ) on each purchase date. Lets you toggle between Monthly cohorts
 * and an All-purchases list.
 */
@Composable
fun RealMarketTrackingTab(
    ticker: String,
    items: List<PhantomInvestmentItem>,
    monthlyCohorts: List<MonthlyDiscretionaryCohort>,
    totalSpent: Double,
    totalPhantomValue: Double,
    totalGainLoss: Double,
    currencyFormat: NumberFormat,
    onRefresh: () -> Unit
) {
    val semColors = MaterialTheme.financeColors
    val isPositive = totalGainLoss >= 0.0
    var showMonthlyView by remember { mutableStateOf(true) }

    // `LazyColumn` is a scrollable vertical list that only draws cards currently visible on screen.
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Summary Hero Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isPositive) semColors.income.copy(alpha = 0.12f)
                    else semColors.expense.copy(alpha = 0.12f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Fake Portfolio ($ticker)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                onClick = onRefresh,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh Benchmark Prices",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isPositive) semColors.income else semColors.expense
                            ) {
                                Text(
                                    text = (if (isPositive) "+" else "") +
                                        currencyFormat.format(totalGainLoss) +
                                        if (totalSpent > 0.0) {
                                            String.format(Locale.US, " (%.1f%%)", (totalGainLoss / totalSpent) * 100.0)
                                        } else "",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = currencyFormat.format(totalPhantomValue),
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold).tabularFigures()
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Discretionary Spent",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currencyFormat.format(totalSpent),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabularFigures()
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Opportunity P&L",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = (if (isPositive) "+" else "") + currencyFormat.format(totalGainLoss),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPositive) semColors.income else semColors.expense
                                ).tabularFigures()
                            )
                        }
                    }

                    Text(
                        text = "Had you put your non-essential spending into $ticker on the day of each spend, this is what that money would be worth today.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Section header with view toggle
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Discretionary Retrospective",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = showMonthlyView,
                        onClick = { showMonthlyView = true },
                        label = { Text("Monthly", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = !showMonthlyView,
                        onClick = { showMonthlyView = false },
                        label = { Text("All (${items.size})", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        if (items.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.TrendingUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No discretionary spending logged yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "When you tag dining, coffee, or frivolous spending as a 'Want' in the categorization queue, it will appear here showing real-time growth in $ticker!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else if (showMonthlyView) {
            items(monthlyCohorts, key = { it.yearMonth.toString() }) { cohort ->
                MonthlyCohortCard(
                    cohort = cohort,
                    ticker = ticker,
                    currencyFormat = currencyFormat
                )
            }
        } else {
            items(items, key = { it.transaction.id }) { item ->
                PhantomTransactionRow(item = item, currencyFormat = currencyFormat)
            }
        }
    }
}

/**
 * Expandable card summarizing one calendar month's discretionary purchases (`cohort`) as if invested
 * in `ticker`. Shows Spent vs Current Value, a 10Y/20Y compound future-value preview, and expands
 * to reveal every individual purchase inside that month.
 */
@Composable
fun MonthlyCohortCard(
    cohort: MonthlyDiscretionaryCohort,
    ticker: String,
    currencyFormat: NumberFormat
) {
    val semColors = MaterialTheme.financeColors
    var isExpanded by remember { mutableStateOf(false) }
    val isPositive = cohort.gainLoss >= 0.0

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Month Title & Status Badge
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
                    Text(
                        text = cohort.monthTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (cohort.isCompletedMonth) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = if (cohort.isCompletedMonth) "Completed" else "In Progress",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = if (cohort.isCompletedMonth) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPositive) semColors.income.copy(alpha = 0.15f) else semColors.expense.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = (if (isPositive) "+" else "") +
                                currencyFormat.format(cohort.gainLoss) +
                                String.format(Locale.US, " (%.1f%%)", cohort.gainLossPct),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (isPositive) semColors.income else semColors.expense
                        ).tabularFigures(),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Spent vs Value
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Non-Essential Spent",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(cohort.totalSpent),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabularFigures()
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Current Value in $ticker",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currencyFormat.format(cohort.totalPhantomValue),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        ).tabularFigures()
                    )
                }
            }

            // Future projections banner for this month's cohort
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("🚀", fontSize = 14.sp)
                        Text(
                            text = "Future value:",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Text(
                        text = "10Y: ${currencyFormat.format(cohort.projected10Y)} • 20Y: ${currencyFormat.format(cohort.projected20Y)}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        ).tabularFigures()
                    )
                }
            }

            // Expand / Collapse line items
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${cohort.items.size} purchase${if (cohort.items.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (isExpanded) "Hide purchases" else "View purchases",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Smoothly expands/collapses the list of individual purchases inside this month's card.
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    cohort.items.forEach { item ->
                        PhantomTransactionRow(item = item, currencyFormat = currencyFormat)
                    }
                }
            }
        }
    }
}

/**
 * Card for a single discretionary purchase (`item`), comparing what you actually paid vs what
 * those phantom shares would be worth today, along with the benchmark price on the spend day vs now.
 */
@Composable
fun PhantomTransactionRow(
    item: PhantomInvestmentItem,
    currencyFormat: NumberFormat
) {
    val semColors = MaterialTheme.financeColors
    val transaction = item.transaction
    val gainLoss = item.gainLoss ?: 0.0
    val isGain = gainLoss >= 0.0
    val hasPrice = item.phantomValue != null
    val dateFormatted = formatTimestamp(transaction.timestampMillis)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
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
                    Text(
                        text = transaction.merchant,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$dateFormatted • Spent ${currencyFormat.format(transaction.amount)}",
                        style = MaterialTheme.typography.bodySmall.tabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (hasPrice) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = "Worth " + currencyFormat.format(item.phantomValue),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = (if (isGain) "+" else "") +
                                    currencyFormat.format(gainLoss) +
                                    String.format(Locale.US, " (%.1f%%)", item.gainLossPct ?: 0.0),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (isGain) semColors.income else semColors.expense
                            ).tabularFigures(),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = TextAlign.End
                        )
                    }
                } else {
                    Text(
                        text = "Calculating...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            if (item.buyPrice != null && item.currentPrice != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${item.ticker} on spend: ${currencyFormat.format(item.buyPrice)}",
                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${item.ticker} now: ${currencyFormat.format(item.currentPrice)}",
                        style = MaterialTheme.typography.labelSmall.tabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Tab 3 ("Projections"):
 * Interactive long-term compound interest simulator. Lets you include/exclude your Real Portfolio
 * starting balance, pick an index fund benchmark (or add a custom fund), adjust monthly deposits
 * (with quick presets or your actual monthly discretionary spend) and expected annual return %,
 * and view 5, 10, 20, and 30-year compound growth cards.
 */
@Composable
fun LongTermProjectionsTab(
    portfolioSummary: PortfolioSummary,
    includePortfolio: Boolean,
    onToggleIncludePortfolio: (Boolean) -> Unit,
    indexFunds: List<com.example.financehome.ui.opportunity.ProjectionIndexOption>,
    selectedIndexTicker: String,
    onSelectIndexFund: (String) -> Unit,
    onOpenAddCustomFund: () -> Unit,
    simulatedMonthly: Double,
    actualMonthlySpend: Double,
    assumedReturn: Double,
    projections: List<ProjectionCardData>,
    currencyFormat: NumberFormat,
    onMonthlyChange: (Double) -> Unit,
    onReturnChange: (Double) -> Unit,
    onUseActualSpend: () -> Unit
) {
    val returnPercent = (assumedReturn * 100.0).roundToInt()

    // `LazyColumn` is a scrollable vertical list that only draws cards currently visible on screen.
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Real Portfolio Starting Balance Toggle Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Starting Real Portfolio",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "${currencyFormat.format(portfolioSummary.totalMarketValue)} across ${portfolioSummary.holdingsCount} holding(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                    Switch(
                        checked = includePortfolio,
                        onCheckedChange = onToggleIncludePortfolio
                    )
                }
            }
        }

        // Index Fund Selector Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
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
                        Text(
                            text = "Select Index Fund Benchmark",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "$selectedIndexTicker • ${String.format(Locale.US, "%.1f", assumedReturn * 100.0)}%/yr",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        indexFunds.forEach { fund ->
                            val isSelected = fund.ticker == selectedIndexTicker
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectIndexFund(fund.ticker) },
                                label = {
                                    Text(
                                        "${fund.ticker} (${String.format(Locale.US, "%.1f", fund.historicalAnnualReturn * 100.0)}%)",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = if (isSelected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null
                            )
                        }

                        AssistChip(
                            onClick = onOpenAddCustomFund,
                            label = { Text("+ Custom Fund") },
                            leadingIcon = {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }

        // Monthly Investment Simulator Control Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Monthly Investment Amount",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = currencyFormat.format(simulatedMonthly) + "/mo",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Round the slider's upper limit up to the next $500 step so actual spending always fits on the slider.
                    val sliderMax = remember(simulatedMonthly, actualMonthlySpend) {
                        val peak = maxOf(1000.0, simulatedMonthly, actualMonthlySpend)
                        (kotlin.math.ceil(peak / 500.0) * 500.0).toFloat()
                    }
                    Slider(
                        value = simulatedMonthly.toFloat().coerceIn(10f, sliderMax),
                        onValueChange = { onMonthlyChange(it.toDouble()) },
                        valueRange = 10f..sliderMax,
                        steps = 39,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Quick presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(50.0, 100.0, 200.0, 500.0).forEach { amt ->
                            OutlinedButton(
                                onClick = { onMonthlyChange(amt) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text("$${amt.toInt()}", fontSize = 12.sp)
                            }
                        }
                    }

                    if (actualMonthlySpend > 0.0) {
                        TextButton(
                            onClick = onUseActualSpend,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Use My Actual Spend (${currencyFormat.format(actualMonthlySpend)}/mo)")
                        }
                    }
                }
            }
        }

        // Return slider
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Assumed Annual Return",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "$returnPercent% per year",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Return slider spans 3% to 18% (`steps = 14` gives 1% increments: 3, 4, 5, ..., 18).
                    Slider(
                        value = (assumedReturn * 100.0).toFloat().coerceIn(3f, 18f),
                        onValueChange = { onReturnChange(it.toDouble() / 100.0) },
                        valueRange = 3f..18f,
                        steps = 14,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Compounds ${if (includePortfolio && portfolioSummary.totalMarketValue > 0.0) "your ${currencyFormat.format(portfolioSummary.totalMarketValue)} portfolio + " else ""}${currencyFormat.format(simulatedMonthly)}/mo in $selectedIndexTicker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }

        // Projections header
        item {
            Text(
                text = "Compound Growth Projections ($selectedIndexTicker)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        }

        // Projection cards for 5, 10, 20, 30 years
        items(projections) { proj ->
            val semColors = MaterialTheme.financeColors
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "${proj.years} YEARS",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Text(
                            text = currencyFormat.format(proj.totalProjectedValue),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = semColors.income
                            ).tabularFigures()
                        )
                    }

                    if (proj.startingPortfolioValue > 0.0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Current Portfolio Growth (${currencyFormat.format(proj.startingPortfolioValue)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currencyFormat.format(proj.portfolioFutureValue),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold).tabularFigures(),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Total Principal + Deposits",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = currencyFormat.format(proj.totalContributions),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold).tabularFigures()
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Compound Gain",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "+" + currencyFormat.format(proj.totalGain),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = semColors.income
                                ).tabularFigures()
                            )
                        }
                    }
                }
            }
        }
    }
}
