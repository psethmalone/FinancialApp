/**
 * What this file is:
 * This is the "brain" (ViewModel) behind the Invest / Opportunity Cost screen. It gathers your
 * real stock portfolio, your non-essential ("discretionary" / "Want") bank spending, and live/historical
 * stock market prices, crunches all the numbers in the background, and hands a clean `OpportunityUiState`
 * to `OpportunityScreen`.
 *
 * How it connects to the rest of the app:
 * - Reads discretionary transactions from `TransactionRepository` (to power the "What If" Fake Portfolio).
 * - Fetches live & historical daily closing prices from `MarketDataRepository` (concurrently, so many
 *   dates load at the same time instead of one-by-one).
 * - Reads and writes your real trades and holdings via `PortfolioRepository` (including Fidelity sync trades).
 * - Uses `InvestmentProjector` (from the domain layer) to calculate 5, 10, 20, and 30-year compound growth.
 * - Exposes `uiState` (a live `StateFlow`) to `OpportunityScreen` and handles user taps via `onEvent(...)`.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to edit: `defaultAssets` (preset benchmark tickers like SPY, QQQ, AAPL) and
 *   `defaultProjectionIndexFunds` (preset index funds and their assumed annual return rates, e.g. `0.10` = 10%),
 *   or the projection horizons `listOf(5, 10, 20, 30)` and default monthly contribution `100.0`.
 * - Leave alone: the `combine(...)` stream wiring, `async`/`awaitAll` concurrent fetching, and `StateFlow` setup,
 *   because changing those can freeze the UI or cause prices to stop updating.
 */
package com.example.financehome.ui.opportunity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeSource
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.HoldingPerformance
import com.example.financehome.data.repository.MarketDataRepository
import com.example.financehome.data.repository.NotificationFilterRepository
import com.example.financehome.data.repository.PortfolioRepository
import com.example.financehome.data.repository.PortfolioSummary
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.InvestmentProjector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * Represents one real-world discretionary purchase (like coffee or dining) re-imagined as if you had
 * bought shares of a benchmark ETF/stock (`ticker`, e.g., SPY) on that exact day.
 *
 * - `transaction`: The original bank purchase.
 * - `ticker`: Benchmark stock/ETF symbol used for comparison.
 * - `buyPrice`: Historical closing price of `ticker` on the day of the purchase (`null` if unavailable).
 * - `currentPrice`: Today's market price of `ticker`.
 * - `phantomValue`: What those phantom shares would be worth today (`(amount / buyPrice) * currentPrice`).
 * - `gainLoss` / `gainLossPct`: Missed profit/loss in dollars and percent compared to what you spent.
 */
data class PhantomInvestmentItem(
    val transaction: Transaction,
    val ticker: String,
    val buyPrice: Double?,
    val currentPrice: Double?,
    val phantomValue: Double?,
    val gainLoss: Double?,
    val gainLossPct: Double?
)

/**
 * Groups all `PhantomInvestmentItem`s from the same calendar month (e.g., "March 2026") into one
 * expandable cohort card on the Fake Portfolio tab, including 10-year and 20-year compound projections
 * if that month's phantom value stays invested.
 */
data class MonthlyDiscretionaryCohort(
    val monthTitle: String,
    val yearMonth: YearMonth,
    val isCompletedMonth: Boolean,
    val totalSpent: Double,
    val totalPhantomValue: Double,
    val gainLoss: Double,
    val gainLossPct: Double,
    val projected10Y: Double,
    val projected20Y: Double,
    val items: List<PhantomInvestmentItem>
)

/**
 * Holds the numbers for one future-horizon card (5, 10, 20, or 30 years) on the Projections tab.
 * Combines growth of your existing real portfolio (`portfolioFutureValue`) plus monthly deposits
 * (`dcaMonthlyValue` = Dollar-Cost Averaging) into `totalProjectedValue`.
 */
data class ProjectionCardData(
    val years: Int,
    val startingPortfolioValue: Double,
    val portfolioFutureValue: Double,
    val dcaMonthlyValue: Double,
    val totalProjectedValue: Double,
    val totalContributions: Double,
    val totalGain: Double
)

/**
 * One selectable index fund option shown as a chip in the Projections tab, with its historical
 * average annual return stored as a decimal (e.g., `0.10` = 10% per year).
 */
data class ProjectionIndexOption(
    val ticker: String,
    val name: String,
    val historicalAnnualReturn: Double
)

/**
 * One selectable benchmark stock or ETF shown as a chip in the Fake Portfolio ("What If") tab.
 */
data class AssetOption(
    val ticker: String,
    val name: String,
    val assetType: String
)

/**
 * ViewModel for the Invest / Opportunity Cost screen.
 * (`@HiltViewModel` and `@Inject` let Android/Hilt automatically supply the three repositories.)
 */
@HiltViewModel
class OpportunityViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val marketDataRepo: MarketDataRepository,
    private val portfolioRepo: PortfolioRepository,
    private val notificationFilterRepo: NotificationFilterRepository
) : ViewModel() {

    // Default benchmark chips shown on the Fake Portfolio ("What If") tab. Safe to add/remove entries.
    private val defaultAssets = listOf(
        AssetOption("SPY", "SPDR S&P 500 ETF", "Index Fund"),
        AssetOption("VOO", "Vanguard S&P 500", "Index Fund"),
        AssetOption("QQQ", "Invesco Nasdaq 100", "Tech ETF"),
        AssetOption("VTI", "Vanguard Total Stock Market", "Index Fund"),
        AssetOption("SCHD", "Schwab US Dividend Equity", "Dividend ETF"),
        AssetOption("AAPL", "Apple Inc.", "Stock"),
        AssetOption("NVDA", "NVIDIA Corporation", "Stock"),
        AssetOption("MSFT", "Microsoft Corporation", "Stock"),
        AssetOption("TSLA", "Tesla Inc.", "Stock")
    )

    // Default index fund chips and historical annual returns shown on the Projections tab.
    private val defaultProjectionIndexFunds = listOf(
        ProjectionIndexOption("SPY", "S&P 500 ETF", 0.10),
        ProjectionIndexOption("VOO", "Vanguard S&P 500", 0.10),
        ProjectionIndexOption("VTI", "Vanguard Total Stock Market", 0.098),
        ProjectionIndexOption("QQQ", "Nasdaq 100 Index", 0.13),
        ProjectionIndexOption("SCHD", "Schwab US Dividend Equity", 0.085),
        ProjectionIndexOption("VT", "Vanguard Total World Index", 0.082)
    )

    // MutableStateFlow holds live, changeable state inside the ViewModel. Whenever `.value` changes,
    // any combined flow watching it automatically recalculates and updates the screen.
    private val isRefreshingPortfolio = MutableStateFlow(false)
    private val livePrices = MutableStateFlow<Map<String, Double>>(emptyMap())
    private val availableAssets = MutableStateFlow(defaultAssets)
    private val selectedTicker = MutableStateFlow("SPY")
    private val projectionIndexOptions = MutableStateFlow(defaultProjectionIndexFunds)
    private val selectedProjectionTicker = MutableStateFlow("SPY")
    private val includePortfolioInProjections = MutableStateFlow(true)
    private val assumedAnnualReturn = MutableStateFlow(0.10)
    private val simulatedMonthlyContribution = MutableStateFlow(100.0)
    private val isRefreshingPrices = MutableStateFlow(false)
    private val refreshTrigger = MutableStateFlow(0L)

    // TAB 1 STREAM (Real Portfolio):
    // Watches saved holdings, trade history, live stock prices, and loading state.
    // Whenever any of those 4 sources updates, it recalculates each holding's market value and P&L.
    private val portfolioStateFlow = combine(
        portfolioRepo.holdings,
        portfolioRepo.trades,
        livePrices,
        isRefreshingPortfolio
    ) { holdingsList, tradesList, priceMap, refreshing ->
        // Only calculate performance for positions where you currently hold > 0 shares.
        val holdingsPerf = holdingsList.filter { it.totalShares > 0.0 }.map { h ->
            // Prefer fresh network price -> built-in fallback price -> your average buy price.
            val price = priceMap[h.ticker] ?: MarketDataRepository.FALLBACK_PRICES[h.ticker] ?: h.averageBuyPrice
            val marketVal = h.totalShares * price
            val gainLoss = marketVal - h.totalCostBasis
            val gainLossPct = if (h.totalCostBasis > 0.0) (gainLoss / h.totalCostBasis) * 100.0 else 0.0
            HoldingPerformance(
                holding = h,
                currentPrice = price,
                currentMarketValue = marketVal,
                totalGainLoss = gainLoss,
                totalGainLossPercent = gainLossPct
            )
        }
        // Sum all holdings together for the top Real Portfolio summary card.
        val totalMarket = holdingsPerf.sumOf { it.currentMarketValue }
        val totalCost = holdingsPerf.sumOf { it.holding.totalCostBasis }
        val totalGain = totalMarket - totalCost
        val totalPct = if (totalCost > 0.0) (totalGain / totalCost) * 100.0 else 0.0
        PortfolioGroupSnapshot(
            rawHoldings = holdingsList,
            portfolioTrades = tradesList,
            isRefreshingPortfolio = refreshing,
            portfolioHoldings = holdingsPerf,
            portfolioSummary = PortfolioSummary(
                totalMarketValue = totalMarket,
                totalCostBasis = totalCost,
                totalGainLoss = totalGain,
                totalGainLossPercent = totalPct,
                holdingsCount = holdingsPerf.size
            )
        )
    }

    // TAB 2 STREAM (Fake Portfolio / "What If"):
    // Watches discretionary ("Want") spending, the chosen benchmark ticker (like SPY/QQQ), and
    // manual refresh triggers. Fetches historical closing prices on each purchase date and compares
    // them against today's price to show what that spent cash would be worth if invested instead.
    private val phantomItemsFlow = combine(
        transactionRepo.getDiscretionaryTransactions(),
        selectedTicker,
        refreshTrigger
    ) { transactions, activeTicker, _ ->
        val benchmarkTicker = activeTicker.uppercase().trim().ifEmpty { "SPY" }
        val debitItems = transactions.filter { it.type == TransactionType.DEBIT && it.isDiscretionary }
        val now = LocalDate.now()
        // Total discretionary spending in the current calendar month (used by "Use My Actual Spend" in Projections).
        val thisMonthSpend = transactions.filter {
            it.type == TransactionType.DEBIT && run {
                val dt = Instant.ofEpochMilli(it.timestampMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                dt.year == now.year && dt.monthValue == now.monthValue
            }
        }.sumOf { it.amount }

        val phantomList = if (debitItems.isEmpty()) {
            emptyList()
        } else {
            isRefreshingPrices.value = true
            try {
                // Switch to Dispatchers.IO (background network/disk thread pool) so network calls never freeze the screen.
                withContext(Dispatchers.IO) {
                    // `coroutineScope` + `async` launches all price requests CONCURRENTLY (at the same time).
                    // Why: if you have 30 discretionary purchases on 25 different days, fetching them one-by-one
                    // would take 25x longer. Deduping by unique calendar day (`distinct()`) and calling `async`
                    // lets all historical close requests + today's current price run in parallel, then `await()`
                    // waits until all results arrive.
                    coroutineScope {
                        val currentPriceDeferred = async { marketDataRepo.getCurrentPrice(benchmarkTicker) }
                        val uniqueEpochDays = debitItems.map { t ->
                            Instant.ofEpochMilli(t.timestampMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        }.distinct()
                        val closeByEpoch = uniqueEpochDays.associateWith { epochDay ->
                            async { marketDataRepo.getClosePrice(benchmarkTicker, epochDay) }
                        }.mapValues { it.value.await() }
                        val currentPrice = currentPriceDeferred.await()

                        // Convert each spending transaction into phantom shares bought at that day's close price.
                        debitItems.map { t ->
                            val epochDay = Instant.ofEpochMilli(t.timestampMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                            val buyPrice = closeByEpoch[epochDay]
                            // Formula: sharesBought = spentAmount / buyPrice; valueToday = sharesBought * currentPrice.
                            val phantomVal = if (buyPrice != null && currentPrice != null && buyPrice > 0.0) {
                                (t.amount / buyPrice) * currentPrice
                            } else null
                            val gainLoss = if (phantomVal != null) phantomVal - t.amount else null
                            val gainLossPct = if (buyPrice != null && currentPrice != null && buyPrice > 0.0) {
                                ((currentPrice - buyPrice) / buyPrice) * 100.0
                            } else null
                            PhantomInvestmentItem(
                                transaction = t,
                                ticker = benchmarkTicker,
                                buyPrice = buyPrice,
                                currentPrice = currentPrice,
                                phantomValue = phantomVal,
                                gainLoss = gainLoss,
                                gainLossPct = gainLossPct
                            )
                        }
                    }
                }
            } finally {
                // Always hide the spinner even if a network lookup fails.
                isRefreshingPrices.value = false
            }
        }
        Triple(thisMonthSpend, phantomList, debitItems)
    }.flowOn(Dispatchers.Default)

    // Groups the 5 Projections-tab controls into one snapshot so the main `combine(...)` stays under its 5-flow limit.
    private val projectionControlsFlow = combine(
        projectionIndexOptions,
        selectedProjectionTicker,
        includePortfolioInProjections,
        assumedAnnualReturn,
        simulatedMonthlyContribution
    ) { options, selectedProjTicker, includePort, annualRet, simMonthly ->
        ProjectionControlsSnapshot(options, selectedProjTicker, includePort, annualRet, simMonthly)
    }

    // Groups Fake Portfolio benchmark metadata into one snapshot.
    private val marketMetaFlow = combine(
        availableAssets,
        selectedTicker,
        isRefreshingPrices
    ) { assets, selTicker, refreshing ->
        Triple(assets, selTicker, refreshing)
    }

    // Tracks whether Fidelity Investments notifications are currently allowed in NotificationFilterRepository.
    private val isFidelityMonitoredFlow = notificationFilterRepo.config.map {
        notificationFilterRepo.isPackageMonitored("com.fidelity.android")
    }

    /**
     * The single live `StateFlow` observed by `OpportunityScreen`.
     * Combines Real Portfolio, Fake Portfolio, Projection controls, Benchmark metadata, and Fidelity filter
     * status, runs monthly cohort grouping + compound projections via `InvestmentProjector` on a background
     * CPU thread (`Dispatchers.Default`), and stays active while the screen is visible (`WhileSubscribed(5000)`).
     */
    val uiState: StateFlow<OpportunityUiState> =
        combine(
            portfolioStateFlow,
            phantomItemsFlow,
            projectionControlsFlow,
            marketMetaFlow,
            isFidelityMonitoredFlow
        ) { port, phantomSnap, projCtrl, marketMeta, isFidelityMonitored ->
            val thisMonthSpend = phantomSnap.first
            val phantomItems = phantomSnap.second
            val totalSpent = phantomItems.sumOf { it.transaction.amount }
            // If a transaction's stock price is still loading/missing, fall back to face value so totals stay sensible.
            val totalPhantomVal = phantomItems.sumOf { it.phantomValue ?: it.transaction.amount }
            val totalMissedGl = totalPhantomVal - totalSpent

            // Group discretionary purchases into calendar-month cohorts (newest month first) and project
            // what each month's phantom portfolio could grow to in 10 and 20 years using `InvestmentProjector`.
            val currentYearMonth = YearMonth.now()
            val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
            val cohorts = phantomItems.groupBy { item ->
                val localDate = Instant.ofEpochMilli(item.transaction.timestampMillis)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                YearMonth.from(localDate)
            }.entries.sortedByDescending { it.key }.map { (ym, cohortItems) ->
                val spent = cohortItems.sumOf { it.transaction.amount }
                val pVal = cohortItems.sumOf { it.phantomValue ?: it.transaction.amount }
                val gl = pVal - spent
                val glPct = if (spent > 0.0) (gl / spent) * 100.0 else 0.0
                val p10 = InvestmentProjector.futureValue(pVal, projCtrl.assumedAnnualReturn, 10)
                val p20 = InvestmentProjector.futureValue(pVal, projCtrl.assumedAnnualReturn, 20)
                MonthlyDiscretionaryCohort(
                    monthTitle = ym.format(formatter),
                    yearMonth = ym,
                    isCompletedMonth = ym.isBefore(currentYearMonth),
                    totalSpent = spent,
                    totalPhantomValue = pVal,
                    gainLoss = gl,
                    gainLossPct = glPct,
                    projected10Y = p10,
                    projected20Y = p20,
                    items = cohortItems.sortedByDescending { it.transaction.timestampMillis }
                )
            }

            // TAB 3 CALCULATIONS (Long-Term Compound Projections):
            // Optionally start from your current Real Portfolio value, then simulate compounding it
            // alongside monthly contributions for 5, 10, 20, and 30 years via `InvestmentProjector`.
            val portfolioBase = if (projCtrl.includePortfolio) port.portfolioSummary.totalMarketValue else 0.0
            val projections = listOf(5, 10, 20, 30).map { yrs ->
                val portfolioFv = InvestmentProjector.futureValue(portfolioBase, projCtrl.assumedAnnualReturn, yrs)
                val dcaFv = InvestmentProjector.dcaFutureValue(projCtrl.simulatedMonthly, projCtrl.assumedAnnualReturn, yrs)
                val totalProj = portfolioFv + dcaFv
                val totalContribs = portfolioBase + (projCtrl.simulatedMonthly * 12.0 * yrs)
                val totalGain = maxOf(0.0, totalProj - totalContribs)
                ProjectionCardData(
                    years = yrs,
                    startingPortfolioValue = portfolioBase,
                    portfolioFutureValue = portfolioFv,
                    dcaMonthlyValue = dcaFv,
                    totalProjectedValue = totalProj,
                    totalContributions = totalContribs,
                    totalGain = totalGain
                )
            }

            OpportunityUiState(
                rawHoldings = port.rawHoldings,
                portfolioTrades = port.portfolioTrades,
                isRefreshingPortfolio = port.isRefreshingPortfolio,
                isFidelityPackageMonitored = isFidelityMonitored,
                portfolioHoldings = port.portfolioHoldings,
                portfolioSummary = port.portfolioSummary,
                selectedTicker = marketMeta.second,
                availableAssets = marketMeta.first,
                isRefreshingPrices = marketMeta.third,
                phantomItems = phantomItems,
                totalSpentOnDiscretionary = totalSpent,
                totalPhantomValue = totalPhantomVal,
                totalMissedGainLoss = totalMissedGl,
                monthlyCohorts = cohorts,
                projectionIndexOptions = projCtrl.options,
                selectedProjectionTicker = projCtrl.selectedTicker,
                includePortfolioInProjections = projCtrl.includePortfolio,
                assumedAnnualReturn = projCtrl.assumedAnnualReturn,
                simulatedMonthlyContribution = projCtrl.simulatedMonthly,
                thisMonthDiscretionarySpend = thisMonthSpend,
                projections = projections
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = OpportunityUiState(
                    availableAssets = defaultAssets,
                    projectionIndexOptions = defaultProjectionIndexFunds
                )
            )

    /**
     * Central event router: receives every `OpportunityUiEvent` from `OpportunityScreen`
     * and updates either in-memory UI controls or saved database records via `PortfolioRepository`.
     */
    fun onEvent(event: OpportunityUiEvent) {
        when (event) {
            is OpportunityUiEvent.SelectTicker -> {
                val clean = event.ticker.uppercase().trim().ifEmpty { "SPY" }
                selectedTicker.value = clean
            }
            is OpportunityUiEvent.AddCustomTicker -> {
                val clean = event.ticker.uppercase().trim()
                if (clean.isNotBlank()) {
                    if (availableAssets.value.none { it.ticker.equals(clean, ignoreCase = true) }) {
                        availableAssets.value = availableAssets.value + AssetOption(clean, event.name.ifBlank { clean }, "Custom")
                    }
                    selectedTicker.value = clean
                }
            }
            is OpportunityUiEvent.SelectProjectionIndexFund -> {
                val clean = event.ticker.uppercase().trim()
                val match = projectionIndexOptions.value.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                selectedProjectionTicker.value = clean
                // Selecting a preset fund automatically applies its historical average return to the slider.
                if (match != null) {
                    assumedAnnualReturn.value = match.historicalAnnualReturn
                }
            }
            is OpportunityUiEvent.AddCustomProjectionIndexFund -> {
                addCustomProjectionIndexFundInternal(event.ticker, event.annualReturnPercent)
            }
            is OpportunityUiEvent.SetIncludePortfolioInProjections -> {
                includePortfolioInProjections.value = event.include
            }
            is OpportunityUiEvent.SetAssumedReturn -> assumedAnnualReturn.value = event.rate
            is OpportunityUiEvent.SetSimulatedMonthlyContribution -> {
                simulatedMonthlyContribution.value = event.amount.coerceAtLeast(10.0)
            }
            OpportunityUiEvent.UseActualSpendForProjection -> {
                val spend = uiState.value.thisMonthDiscretionarySpend
                if (spend > 0.0) {
                    simulatedMonthlyContribution.value = spend
                }
            }
            // Changing `refreshTrigger` to the current timestamp forces `phantomItemsFlow` to re-run.
            OpportunityUiEvent.RefreshPrices -> refreshTrigger.value = System.currentTimeMillis()
            is OpportunityUiEvent.RefreshPortfolioPrices -> refreshPortfolioPricesInternal(
                holdingsToRefresh = uiState.value.rawHoldings,
                forceRefresh = event.forceRefresh
            )
            // `viewModelScope.launch` runs database writes in the background without freezing the UI.
            is OpportunityUiEvent.AddManualTrade -> viewModelScope.launch {
                portfolioRepo.recordTrade(
                    ticker = event.ticker,
                    action = event.action,
                    shares = event.shares,
                    pricePerShare = event.pricePerShare,
                    source = TradeSource.MANUAL,
                    notes = event.notes
                )
                // Immediately refresh market prices so the new or updated holding shows a live quote.
                refreshPortfolioPricesInternal(
                    holdingsToRefresh = portfolioRepo.holdings.firstOrNull() ?: emptyList(),
                    forceRefresh = true
                )
            }
            is OpportunityUiEvent.SetManualHolding -> viewModelScope.launch {
                portfolioRepo.setHolding(event.ticker, event.shares, event.averageCost)
                refreshPortfolioPricesInternal(
                    holdingsToRefresh = portfolioRepo.holdings.firstOrNull() ?: emptyList(),
                    forceRefresh = true
                )
            }
            is OpportunityUiEvent.DeleteTrade -> viewModelScope.launch {
                portfolioRepo.deleteTrade(event.trade)
            }
            is OpportunityUiEvent.DeleteHolding -> viewModelScope.launch {
                portfolioRepo.deleteHolding(event.holding)
            }
        }
    }

    /**
     * Validates and adds a user-entered custom index fund to `projectionIndexOptions`, clamping the
     * annual return between 1% (`0.01`) and 30% (`0.30`) so projections stay realistic.
     */
    private fun addCustomProjectionIndexFundInternal(ticker: String, annualReturnPercent: Double) {
        val clean = ticker.uppercase().trim()
        if (clean.isBlank()) return
        val rateFraction = (annualReturnPercent / 100.0).coerceIn(0.01, 0.30)
        val existing = projectionIndexOptions.value.any { it.ticker.equals(clean, ignoreCase = true) }
        if (!existing) {
            projectionIndexOptions.value = projectionIndexOptions.value + ProjectionIndexOption(
                ticker = clean,
                name = "$clean Index",
                historicalAnnualReturn = rateFraction
            )
        }
        selectedProjectionTicker.value = clean
        assumedAnnualReturn.value = rateFraction
    }

    /**
     * Fetches current market prices for all given Real Portfolio holdings in parallel (`async` + `awaitAll`)
     * on `Dispatchers.IO` and merges them into `livePrices`.
     */
    private fun refreshPortfolioPricesInternal(
        holdingsToRefresh: List<PortfolioHolding>,
        forceRefresh: Boolean
    ) {
        if (holdingsToRefresh.isEmpty()) return
        viewModelScope.launch {
            isRefreshingPortfolio.value = true
            try {
                val map = withContext(Dispatchers.IO) {
                    coroutineScope {
                        // Fetch one price per unique ticker concurrently, falling back to cached/average cost if offline.
                        holdingsToRefresh.distinctBy { it.ticker }.map { h ->
                            async {
                                val price = marketDataRepo.getCurrentPrice(h.ticker, forceRefresh = forceRefresh)
                                    ?: MarketDataRepository.FALLBACK_PRICES[h.ticker]
                                    ?: h.averageBuyPrice
                                h.ticker to price
                            }
                        }.awaitAll().toMap()
                    }
                }
                livePrices.value = livePrices.value + map
            } catch (_: Exception) {
            } finally {
                isRefreshingPortfolio.value = false
            }
        }
    }

    // Runs once when the ViewModel is created: automatically fetches quotes for any held stocks
    // (for example, newly synced Fidelity trades) that don't have a live price loaded yet.
    init {
        viewModelScope.launch {
            portfolioRepo.holdings.collect { holdings ->
                val missing = holdings.filter {
                    it.totalShares > 0.0 && !livePrices.value.containsKey(it.ticker)
                }
                if (missing.isNotEmpty()) {
                    refreshPortfolioPricesInternal(missing, forceRefresh = false)
                }
            }
        }
    }

    // Internal helper containers used only to bundle multiple Flow values inside `combine(...)`.
    private data class PortfolioGroupSnapshot(
        val rawHoldings: List<PortfolioHolding>,
        val portfolioTrades: List<PortfolioTrade>,
        val isRefreshingPortfolio: Boolean,
        val portfolioHoldings: List<HoldingPerformance>,
        val portfolioSummary: PortfolioSummary
    )

    private data class ProjectionControlsSnapshot(
        val options: List<ProjectionIndexOption>,
        val selectedTicker: String,
        val includePortfolio: Boolean,
        val assumedAnnualReturn: Double,
        val simulatedMonthly: Double
    )
}
