package com.example.financehome.ui.opportunity

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.repository.HoldingPerformance
import com.example.financehome.data.repository.PortfolioSummary

@Immutable
data class OpportunityUiState(
    val rawHoldings: List<PortfolioHolding> = emptyList(),
    val portfolioTrades: List<PortfolioTrade> = emptyList(),
    val isRefreshingPortfolio: Boolean = false,
    val portfolioHoldings: List<HoldingPerformance> = emptyList(),
    val portfolioSummary: PortfolioSummary = PortfolioSummary(0.0, 0.0, 0.0, 0.0, 0),
    val selectedTicker: String = "SPY",
    val availableAssets: List<AssetOption> = emptyList(),
    val isRefreshingPrices: Boolean = false,
    val phantomItems: List<PhantomInvestmentItem> = emptyList(),
    val totalSpentOnDiscretionary: Double = 0.0,
    val totalPhantomValue: Double = 0.0,
    val totalMissedGainLoss: Double = 0.0,
    val monthlyCohorts: List<MonthlyDiscretionaryCohort> = emptyList(),
    val projectionIndexOptions: List<ProjectionIndexOption> = emptyList(),
    val selectedProjectionTicker: String = "SPY",
    val includePortfolioInProjections: Boolean = true,
    val assumedAnnualReturn: Double = 0.10,
    val simulatedMonthlyContribution: Double = 100.0,
    val thisMonthDiscretionarySpend: Double = 0.0,
    val projections: List<ProjectionCardData> = emptyList()
)

sealed interface OpportunityUiEvent {
    data class SelectTicker(val ticker: String) : OpportunityUiEvent
    data class AddCustomTicker(val ticker: String, val name: String = ticker) : OpportunityUiEvent
    data class SelectProjectionIndexFund(val ticker: String) : OpportunityUiEvent
    data class AddCustomProjectionIndexFund(val ticker: String, val annualReturnPercent: Double = 10.0) : OpportunityUiEvent
    data class SetIncludePortfolioInProjections(val include: Boolean) : OpportunityUiEvent
    data class SetAssumedReturn(val rate: Double) : OpportunityUiEvent
    data class SetSimulatedMonthlyContribution(val amount: Double) : OpportunityUiEvent
    data object UseActualSpendForProjection : OpportunityUiEvent
    data object RefreshPrices : OpportunityUiEvent
    data class RefreshPortfolioPrices(val forceRefresh: Boolean = true) : OpportunityUiEvent
    data class AddManualTrade(
        val ticker: String,
        val action: TradeAction,
        val shares: Double,
        val pricePerShare: Double,
        val notes: String? = null
    ) : OpportunityUiEvent
    data class SetManualHolding(val ticker: String, val shares: Double, val averageCost: Double) : OpportunityUiEvent
    data class DeleteTrade(val trade: PortfolioTrade) : OpportunityUiEvent
    data class DeleteHolding(val holding: PortfolioHolding) : OpportunityUiEvent
}
