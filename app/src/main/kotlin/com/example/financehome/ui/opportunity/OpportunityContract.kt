/**
 * What this file is:
 * This is the "menu and order slip" (the UI Contract) for the Invest / Opportunity Cost screen.
 * It defines two things:
 * 1. `OpportunityUiState` — all the numbers and lists the screen needs to display at any moment.
 * 2. `OpportunityUiEvent` — every button tap, slider drag, or dialog submission the user can perform.
 *
 * How it connects to the rest of the app:
 * - `OpportunityViewModel` builds `OpportunityUiState` from your real portfolio, your bank transactions,
 *   and stock prices, and listens for `OpportunityUiEvent` actions when you tap something.
 * - `OpportunityScreen` reads `OpportunityUiState` to draw the 3 tabs ("Real Portfolio",
 *   "Fake Portfolio ('What If')", and "Projections") and sends `OpportunityUiEvent`s back when you interact.
 *
 * Safe for beginners to edit vs leave alone:
 * - Safe to tweak: default starting values like `"SPY"`, `0.10` (10% return), or `100.0` ($100/mo),
 *   as long as they stay sensible numbers.
 * - Leave alone: property names, types, and `sealed interface` event names, because `OpportunityViewModel`
 *   and `OpportunityScreen` rely on these exact names to communicate.
 */
package com.example.financehome.ui.opportunity

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.repository.HoldingPerformance
import com.example.financehome.data.repository.PortfolioSummary

/**
 * A single, immutable snapshot of everything shown on the Invest / Opportunity Cost screen.
 * (`@Immutable` tells Jetpack Compose that once created, this object won't secretly change,
 * which helps the phone avoid unnecessary screen redraws.)
 *
 * Grouped by the 3 tabs:
 * - Real Portfolio tab: `rawHoldings`, `portfolioTrades`, `isRefreshingPortfolio`,
 *   `portfolioHoldings` (with live prices and gain/loss), and `portfolioSummary` (totals).
 * - Fake Portfolio ("What If") tab: `selectedTicker` (benchmark like SPY or QQQ), `availableAssets`,
 *   `isRefreshingPrices`, `phantomItems` (each discretionary purchase converted into phantom shares),
 *   `totalSpentOnDiscretionary`, `totalPhantomValue`, `totalMissedGainLoss`, and `monthlyCohorts`.
 * - Projections tab: `projectionIndexOptions`, `selectedProjectionTicker`,
 *   `includePortfolioInProjections`, `assumedAnnualReturn`, `simulatedMonthlyContribution`,
 *   `thisMonthDiscretionarySpend`, and `projections` (5, 10, 20, and 30-year cards).
 */
@Immutable
data class OpportunityUiState(
    val rawHoldings: List<PortfolioHolding> = emptyList(),
    val portfolioTrades: List<PortfolioTrade> = emptyList(),
    val isRefreshingPortfolio: Boolean = false,
    val isFidelityPackageMonitored: Boolean = true,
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

/**
 * Every user action that `OpportunityScreen` can send to `OpportunityViewModel`.
 * Think of a `sealed interface` as a fixed checklist of allowed actions so the ViewModel
 * is guaranteed to handle every possible button tap or slider change.
 */
sealed interface OpportunityUiEvent {
    // Switch the benchmark stock/ETF used in the "What If" Fake Portfolio tab (e.g. SPY -> QQQ).
    data class SelectTicker(val ticker: String) : OpportunityUiEvent
    // Add a custom stock/ETF ticker to the "What If" benchmark chip bar.
    data class AddCustomTicker(val ticker: String, val name: String = ticker) : OpportunityUiEvent
    // Pick an index fund benchmark in the Projections tab (updates assumed annual return).
    data class SelectProjectionIndexFund(val ticker: String) : OpportunityUiEvent
    // Add your own custom index fund and expected yearly return % to the Projections tab.
    data class AddCustomProjectionIndexFund(val ticker: String, val annualReturnPercent: Double = 10.0) : OpportunityUiEvent
    // Toggle whether your real portfolio balance is included as the starting balance in Projections.
    data class SetIncludePortfolioInProjections(val include: Boolean) : OpportunityUiEvent
    // Update the assumed annual return rate when dragging the Projections return slider (e.g. 0.10 = 10%).
    data class SetAssumedReturn(val rate: Double) : OpportunityUiEvent
    // Update the monthly deposit amount when dragging the Projections monthly slider or tapping presets.
    data class SetSimulatedMonthlyContribution(val amount: Double) : OpportunityUiEvent
    // Copy this month's real discretionary ("Want") spending into the Projections monthly slider.
    data object UseActualSpendForProjection : OpportunityUiEvent
    // Re-fetch historical & current market prices for the "What If" Fake Portfolio tab.
    data object RefreshPrices : OpportunityUiEvent
    // Re-fetch live market prices for all holdings in your Real Portfolio tab.
    data class RefreshPortfolioPrices(val forceRefresh: Boolean = true) : OpportunityUiEvent
    // Record a manual BUY or SELL trade in your Real Portfolio (updates holdings and trade history).
    data class AddManualTrade(
        val ticker: String,
        val action: TradeAction,
        val shares: Double,
        val pricePerShare: Double,
        val notes: String? = null
    ) : OpportunityUiEvent
    // Directly set/overwrite the total shares and average buy price for a stock you already own.
    data class SetManualHolding(val ticker: String, val shares: Double, val averageCost: Double) : OpportunityUiEvent
    // Delete a single trade record from Real Portfolio history.
    data class DeleteTrade(val trade: PortfolioTrade) : OpportunityUiEvent
    // Remove a stock holding from Real Portfolio (keeps historical trade log intact).
    data class DeleteHolding(val holding: PortfolioHolding) : OpportunityUiEvent
}
