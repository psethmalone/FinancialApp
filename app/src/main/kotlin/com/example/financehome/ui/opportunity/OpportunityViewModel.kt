package com.example.financehome.ui.opportunity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.model.TradeSource
import com.example.financehome.data.repository.HoldingPerformance
import com.example.financehome.data.repository.MarketDataRepository
import com.example.financehome.data.repository.PortfolioRepository
import com.example.financehome.data.repository.PortfolioSummary
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.InvestmentProjector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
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
    val assetType: String // "Index Fund", "Tech Stock", etc.
)

@HiltViewModel
class OpportunityViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val marketDataRepo: MarketDataRepository,
    private val portfolioRepo: PortfolioRepository
) : ViewModel() {

    // ── Real Portfolio ─────────────────────────────────────────────────────────

    val rawHoldings: StateFlow<List<PortfolioHolding>> =
        portfolioRepo.holdings
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val portfolioTrades: StateFlow<List<PortfolioTrade>> =
        portfolioRepo.trades
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val isRefreshingPortfolio = MutableStateFlow(false)

    // Map of live prices: Ticker -> Price
    private val livePrices = MutableStateFlow<Map<String, Double>>(emptyMap())

    val portfolioHoldings: StateFlow<List<HoldingPerformance>> =
        combine(rawHoldings, livePrices) { holdingsList, priceMap ->
            holdingsList.filter { it.totalShares > 0.0 }.map { h ->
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
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val portfolioSummary: StateFlow<PortfolioSummary> =
        portfolioHoldings.map { list ->
            val totalMarket = list.sumOf { it.currentMarketValue }
            val totalCost = list.sumOf { it.holding.totalCostBasis }
            val totalGain = totalMarket - totalCost
            val totalPct = if (totalCost > 0.0) (totalGain / totalCost) * 100.0 else 0.0
            PortfolioSummary(
                totalMarketValue = totalMarket,
                totalCostBasis = totalCost,
                totalGainLoss = totalGain,
                totalGainLossPercent = totalPct,
                holdingsCount = list.size
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PortfolioSummary(0.0, 0.0, 0.0, 0.0, 0)
        )

    // Preset list of popular index funds and stocks
    val defaultAssets = listOf(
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

    val availableAssets = MutableStateFlow(defaultAssets)

    // Fake Portfolio strictly tracks S&P 500 (SPY) against discretionary spending
    val selectedTicker = MutableStateFlow("SPY")

    // Index fund benchmark options for Long-Term Projections
    val defaultProjectionIndexFunds = listOf(
        ProjectionIndexOption("SPY", "S&P 500 ETF", 0.10),
        ProjectionIndexOption("VOO", "Vanguard S&P 500", 0.10),
        ProjectionIndexOption("VTI", "Vanguard Total Stock Market", 0.098),
        ProjectionIndexOption("QQQ", "Nasdaq 100 Index", 0.13),
        ProjectionIndexOption("SCHD", "Schwab US Dividend Equity", 0.085),
        ProjectionIndexOption("VT", "Vanguard Total World Index", 0.082)
    )
    val projectionIndexOptions = MutableStateFlow(defaultProjectionIndexFunds)
    val selectedProjectionTicker = MutableStateFlow("SPY")
    val includePortfolioInProjections = MutableStateFlow(true)

    // Configurable assumed rate of return (defaults to 10.0% matching S&P 500 benchmark)
    val assumedAnnualReturn = MutableStateFlow(0.10)

    // Interactive monthly contribution for projection tab (defaults to $100 or actual spend)
    val simulatedMonthlyContribution = MutableStateFlow(100.0)

    val isRefreshingPrices = MutableStateFlow(false)
    private val refreshTrigger = MutableStateFlow(0L)

    // All discretionary transactions from DB
    val discretionaryTransactions: StateFlow<List<Transaction>> =
        transactionRepo.getDiscretionaryTransactions()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    // Actual discretionary spending this month, fully reactive
    val thisMonthDiscretionarySpend: StateFlow<Double> =
        discretionaryTransactions.map { transactions ->
            val now = LocalDate.now()
            val thisMonthDebitTransactions = transactions.filter {
                it.type == TransactionType.DEBIT &&
                        run {
                            val dt = Instant.ofEpochMilli(it.timestampMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                            dt.year == now.year && dt.monthValue == now.monthValue
                        }
            }
            thisMonthDebitTransactions.sumOf { it.amount }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    // Real-world phantom portfolio items for all discretionary transactions in S&P 500 (SPY), fully reactive
    val phantomItems: StateFlow<List<PhantomInvestmentItem>> =
        combine(discretionaryTransactions, refreshTrigger) { transactions, _ ->
            val sp500Ticker = "SPY"
            val debitItems = transactions.filter { it.type == TransactionType.DEBIT && it.isDiscretionary }
            if (debitItems.isEmpty()) {
                emptyList()
            } else {
                isRefreshingPrices.value = true
                try {
                    withContext(Dispatchers.IO) {
                        val currentPrice = marketDataRepo.getCurrentPrice(sp500Ticker)

                        debitItems.map { t ->
                            val date = Instant.ofEpochMilli(t.timestampMillis).atZone(ZoneOffset.UTC).toLocalDate()
                            val epochDay = date.toEpochDay()
                            val buyPrice = marketDataRepo.getClosePrice(sp500Ticker, epochDay)

                            val phantomVal = if (buyPrice != null && currentPrice != null && buyPrice > 0.0) {
                                (t.amount / buyPrice) * currentPrice
                            } else null

                            val gainLoss = if (phantomVal != null) phantomVal - t.amount else null
                            val gainLossPct = if (buyPrice != null && currentPrice != null && buyPrice > 0.0) {
                                ((currentPrice - buyPrice) / buyPrice) * 100.0
                            } else null

                            PhantomInvestmentItem(
                                transaction = t,
                                ticker = sp500Ticker,
                                buyPrice = buyPrice,
                                currentPrice = currentPrice,
                                phantomValue = phantomVal,
                                gainLoss = gainLoss,
                                gainLossPct = gainLossPct
                            )
                        }
                    }
                } finally {
                    isRefreshingPrices.value = false
                }
            }
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Projections combining current Real Portfolio balance + monthly contributions at selected Index Fund rate
    val projections: StateFlow<List<ProjectionCardData>> =
        combine(
            portfolioSummary,
            includePortfolioInProjections,
            simulatedMonthlyContribution,
            assumedAnnualReturn
        ) { summary, includePortfolio, monthly, rate ->
            val portfolioBase = if (includePortfolio) summary.totalMarketValue else 0.0
            listOf(5, 10, 20, 30).map { yrs ->
                val portfolioFv = InvestmentProjector.futureValue(portfolioBase, rate, yrs)
                val dcaFv = InvestmentProjector.dcaFutureValue(monthly, rate, yrs)
                val totalProj = portfolioFv + dcaFv
                val totalContribs = portfolioBase + (monthly * 12.0 * yrs)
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
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val totalSpentOnDiscretionary: StateFlow<Double> =
        phantomItems.map { items ->
            items.sumOf { it.transaction.amount }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    val totalPhantomValue: StateFlow<Double> =
        phantomItems.map { items ->
            items.sumOf { it.phantomValue ?: it.transaction.amount }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    val totalMissedGainLoss: StateFlow<Double> =
        combine(totalSpentOnDiscretionary, totalPhantomValue) { spent, current ->
            current - spent
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    val monthlyCohorts: StateFlow<List<MonthlyDiscretionaryCohort>> =
        combine(phantomItems, assumedAnnualReturn) { items, rate ->
            val currentYearMonth = YearMonth.now()
            val grouped = items.groupBy { item ->
                val localDate = Instant.ofEpochMilli(item.transaction.timestampMillis)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                YearMonth.from(localDate)
            }
            val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
            grouped.entries
                .sortedByDescending { it.key }
                .map { (ym, cohortItems) ->
                    val spent = cohortItems.sumOf { it.transaction.amount }
                    val phantomVal = cohortItems.sumOf { it.phantomValue ?: it.transaction.amount }
                    val gl = phantomVal - spent
                    val glPct = if (spent > 0.0) (gl / spent) * 100.0 else 0.0
                    val p10 = InvestmentProjector.futureValue(phantomVal, rate, 10)
                    val p20 = InvestmentProjector.futureValue(phantomVal, rate, 20)
                    val isCompleted = ym.isBefore(currentYearMonth)
                    val title = ym.format(formatter)

                    MonthlyDiscretionaryCohort(
                        monthTitle = title,
                        yearMonth = ym,
                        isCompletedMonth = isCompleted,
                        totalSpent = spent,
                        totalPhantomValue = phantomVal,
                        gainLoss = gl,
                        gainLossPct = glPct,
                        projected10Y = p10,
                        projected20Y = p20,
                        items = cohortItems.sortedByDescending { it.transaction.timestampMillis }
                    )
                }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun selectTicker(ticker: String) {
        selectedTicker.value = "SPY"
    }

    fun selectProjectionIndexFund(ticker: String) {
        val clean = ticker.uppercase().trim()
        val match = projectionIndexOptions.value.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
        selectedProjectionTicker.value = clean
        if (match != null) {
            assumedAnnualReturn.value = match.historicalAnnualReturn
        }
    }

    fun addCustomProjectionIndexFund(ticker: String, annualReturnPercent: Double = 10.0) {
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

    fun setIncludePortfolioInProjections(include: Boolean) {
        includePortfolioInProjections.value = include
    }

    fun addCustomTicker(ticker: String, name: String = ticker) {
        addCustomProjectionIndexFund(ticker, assumedAnnualReturn.value * 100.0)
    }

    fun setAssumedReturn(rate: Double) {
        assumedAnnualReturn.value = rate
    }

    fun setSimulatedMonthlyContribution(amount: Double) {
        simulatedMonthlyContribution.value = amount.coerceAtLeast(10.0)
    }

    fun useActualSpendForProjection() {
        if (thisMonthDiscretionarySpend.value > 0.0) {
            simulatedMonthlyContribution.value = thisMonthDiscretionarySpend.value
        }
    }

    fun refreshPrices() {
        refreshTrigger.value = System.currentTimeMillis()
    }

    // ── Real Portfolio Actions ─────────────────────────────────────────────────

    fun refreshPortfolioPrices(
        holdingsToRefresh: List<PortfolioHolding> = rawHoldings.value,
        forceRefresh: Boolean = true
    ) {
        if (holdingsToRefresh.isEmpty()) return
        viewModelScope.launch {
            isRefreshingPortfolio.value = true
            try {
                val map = withContext(Dispatchers.IO) {
                    val fetched = mutableMapOf<String, Double>()
                    for (h in holdingsToRefresh) {
                        val price = marketDataRepo.getCurrentPrice(h.ticker, forceRefresh = forceRefresh)
                            ?: MarketDataRepository.FALLBACK_PRICES[h.ticker]
                            ?: h.averageBuyPrice
                        fetched[h.ticker] = price
                    }
                    fetched
                }
                livePrices.value = livePrices.value + map
            } catch (_: Exception) {
            } finally {
                isRefreshingPortfolio.value = false
            }
        }
    }

    fun addManualTrade(
        ticker: String,
        action: TradeAction,
        shares: Double,
        pricePerShare: Double,
        notes: String? = null
    ) {
        viewModelScope.launch {
            portfolioRepo.recordTrade(
                ticker = ticker,
                action = action,
                shares = shares,
                pricePerShare = pricePerShare,
                source = TradeSource.MANUAL,
                notes = notes
            )
            refreshPortfolioPrices()
        }
    }

    fun setManualHolding(ticker: String, shares: Double, averageCost: Double) {
        viewModelScope.launch {
            portfolioRepo.setHolding(ticker, shares, averageCost)
            refreshPortfolioPrices()
        }
    }

    fun deleteTrade(trade: PortfolioTrade) {
        viewModelScope.launch {
            portfolioRepo.deleteTrade(trade)
        }
    }

    fun deleteHolding(holding: PortfolioHolding) {
        viewModelScope.launch {
            portfolioRepo.deleteHolding(holding)
        }
    }

    init {
        viewModelScope.launch {
            rawHoldings.collect { holdings ->
                val missing = holdings.filter {
                    it.totalShares > 0.0 && !livePrices.value.containsKey(it.ticker)
                }
                if (missing.isNotEmpty()) {
                    refreshPortfolioPrices(missing, forceRefresh = false)
                }
            }
        }
    }
}
