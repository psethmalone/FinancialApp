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

data class PhantomInvestmentItem(
    val transaction: Transaction,
    val ticker: String,
    val buyPrice: Double?,
    val currentPrice: Double?,
    val phantomValue: Double?,
    val gainLoss: Double?,
    val gainLossPct: Double?
)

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

data class ProjectionCardData(
    val years: Int,
    val startingPortfolioValue: Double,
    val portfolioFutureValue: Double,
    val dcaMonthlyValue: Double,
    val totalProjectedValue: Double,
    val totalContributions: Double,
    val totalGain: Double
)

data class ProjectionIndexOption(
    val ticker: String,
    val name: String,
    val historicalAnnualReturn: Double
)

data class AssetOption(
    val ticker: String,
    val name: String,
    val assetType: String
)

@HiltViewModel
class OpportunityViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val marketDataRepo: MarketDataRepository,
    private val portfolioRepo: PortfolioRepository
) : ViewModel() {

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

    private val defaultProjectionIndexFunds = listOf(
        ProjectionIndexOption("SPY", "S&P 500 ETF", 0.10),
        ProjectionIndexOption("VOO", "Vanguard S&P 500", 0.10),
        ProjectionIndexOption("VTI", "Vanguard Total Stock Market", 0.098),
        ProjectionIndexOption("QQQ", "Nasdaq 100 Index", 0.13),
        ProjectionIndexOption("SCHD", "Schwab US Dividend Equity", 0.085),
        ProjectionIndexOption("VT", "Vanguard Total World Index", 0.082)
    )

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

    private val portfolioStateFlow = combine(
        portfolioRepo.holdings,
        portfolioRepo.trades,
        livePrices,
        isRefreshingPortfolio
    ) { holdingsList, tradesList, priceMap, refreshing ->
        val holdingsPerf = holdingsList.filter { it.totalShares > 0.0 }.map { h ->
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

    private val phantomItemsFlow = combine(
        transactionRepo.getDiscretionaryTransactions(),
        selectedTicker,
        refreshTrigger
    ) { transactions, activeTicker, _ ->
        val benchmarkTicker = activeTicker.uppercase().trim().ifEmpty { "SPY" }
        val debitItems = transactions.filter { it.type == TransactionType.DEBIT && it.isDiscretionary }
        val now = LocalDate.now()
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
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        val currentPriceDeferred = async { marketDataRepo.getCurrentPrice(benchmarkTicker) }
                        val uniqueEpochDays = debitItems.map { t ->
                            Instant.ofEpochMilli(t.timestampMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                        }.distinct()
                        val closeByEpoch = uniqueEpochDays.associateWith { epochDay ->
                            async { marketDataRepo.getClosePrice(benchmarkTicker, epochDay) }
                        }.mapValues { it.value.await() }
                        val currentPrice = currentPriceDeferred.await()

                        debitItems.map { t ->
                            val epochDay = Instant.ofEpochMilli(t.timestampMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                            val buyPrice = closeByEpoch[epochDay]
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
                isRefreshingPrices.value = false
            }
        }
        Triple(thisMonthSpend, phantomList, debitItems)
    }.flowOn(Dispatchers.Default)

    private val projectionControlsFlow = combine(
        projectionIndexOptions,
        selectedProjectionTicker,
        includePortfolioInProjections,
        assumedAnnualReturn,
        simulatedMonthlyContribution
    ) { options, selectedProjTicker, includePort, annualRet, simMonthly ->
        ProjectionControlsSnapshot(options, selectedProjTicker, includePort, annualRet, simMonthly)
    }

    private val marketMetaFlow = combine(
        availableAssets,
        selectedTicker,
        isRefreshingPrices
    ) { assets, selTicker, refreshing ->
        Triple(assets, selTicker, refreshing)
    }

    val uiState: StateFlow<OpportunityUiState> =
        combine(
            portfolioStateFlow,
            phantomItemsFlow,
            projectionControlsFlow,
            marketMetaFlow
        ) { port, phantomSnap, projCtrl, marketMeta ->
            val thisMonthSpend = phantomSnap.first
            val phantomItems = phantomSnap.second
            val totalSpent = phantomItems.sumOf { it.transaction.amount }
            val totalPhantomVal = phantomItems.sumOf { it.phantomValue ?: it.transaction.amount }
            val totalMissedGl = totalPhantomVal - totalSpent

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
            OpportunityUiEvent.RefreshPrices -> refreshTrigger.value = System.currentTimeMillis()
            is OpportunityUiEvent.RefreshPortfolioPrices -> refreshPortfolioPricesInternal(
                holdingsToRefresh = uiState.value.rawHoldings,
                forceRefresh = event.forceRefresh
            )
            is OpportunityUiEvent.AddManualTrade -> viewModelScope.launch {
                portfolioRepo.recordTrade(
                    ticker = event.ticker,
                    action = event.action,
                    shares = event.shares,
                    pricePerShare = event.pricePerShare,
                    source = TradeSource.MANUAL,
                    notes = event.notes
                )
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
