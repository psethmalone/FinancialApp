/**
 * WHAT THIS FILE IS:
 * This is the "Stock Portfolio & Trade Manager" (a Repository). It records stock buys and sells,
 * updates your current share counts and average cost basis, and manages watchlist tickers.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads and writes `PortfolioHolding` and `PortfolioTrade` rows through `PortfolioDao` in
 *   the phone's Room database, exposing live `holdings` and `trades` `Flow` streams to screens.
 * - Talks to `MarketDataRepository` when a brokerage notification (like Robinhood or Fidelity)
 *   only reports a dollar amount and needs today's share price to estimate how many shares were
 *   bought or sold.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Nothing UI-facing here.
 * - LEAVE ALONE: Cost-basis math inside `recordTrade` (average buy price and proportional cost
 *   reduction on SELL) so gain/loss percentages stay accurate.
 */
package com.example.financehome.data.repository

import com.example.financehome.data.local.PortfolioDao
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.model.TradeSource
import com.example.financehome.service.ParsedBrokerageTrade
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Summary of a single stock/ETF position combined with today's live market price. */
data class HoldingPerformance(
    val holding: PortfolioHolding,
    val currentPrice: Double,
    val currentMarketValue: Double,
    val totalGainLoss: Double,
    val totalGainLossPercent: Double
)

/** Roll-up totals across the entire investment portfolio shown at the top of the Portfolio screen. */
data class PortfolioSummary(
    val totalMarketValue: Double,
    val totalCostBasis: Double,
    val totalGainLoss: Double,
    val totalGainLossPercent: Double,
    val holdingsCount: Int
)

/**
 * Singleton Repository that records stock trades, keeps each ticker's average cost basis up to
 * date, and streams live holdings/trades from Room.
 */
@Singleton
class PortfolioRepository @Inject constructor(
    private val portfolioDao: PortfolioDao,
    private val marketDataRepo: MarketDataRepository
) {
    /** Live stream of all owned stocks/ETFs and watchlist items. */
    val holdings: Flow<List<PortfolioHolding>> = portfolioDao.getAllHoldings()
    /** Live stream of every recorded BUY/SELL trade in history. */
    val trades: Flow<List<PortfolioTrade>> = portfolioDao.getAllTrades()

    /**
     * Logs a BUY or SELL trade for [ticker] (`shares` at `pricePerShare`) into `portfolio_trades`
     * and recalculates the running share count, total cost basis, and average buy price in
     * `portfolio_holdings`.
     */
    suspend fun recordTrade(
        ticker: String,
        action: TradeAction,
        shares: Double,
        pricePerShare: Double,
        source: TradeSource = TradeSource.MANUAL,
        rawText: String? = null,
        notes: String? = null,
        timestampMillis: Long = System.currentTimeMillis()
    ): PortfolioHolding {
        val symbol = ticker.uppercase().trim()
        val totalAmount = shares * pricePerShare
        val trade = PortfolioTrade(
            id = UUID.randomUUID().toString(),
            ticker = symbol,
            action = action,
            shares = shares,
            pricePerShare = pricePerShare,
            totalAmount = totalAmount,
            timestampMillis = timestampMillis,
            source = source,
            rawNotificationText = rawText,
            notes = notes
        )
        portfolioDao.insertTrade(trade)

        // Look up whether we already hold shares of this ticker, then adjust totals accordingly.
        val existing = portfolioDao.getHoldingByTicker(symbol)
        val updatedHolding = if (existing == null) {
            if (action == TradeAction.BUY) {
                PortfolioHolding(
                    ticker = symbol,
                    totalShares = shares,
                    totalCostBasis = totalAmount,
                    averageBuyPrice = pricePerShare,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            } else {
                PortfolioHolding(
                    ticker = symbol,
                    totalShares = 0.0,
                    totalCostBasis = 0.0,
                    averageBuyPrice = 0.0,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        } else {
            if (action == TradeAction.BUY) {
                // Weighted average: add new dollars to old cost basis and divide by total shares.
                val newShares = existing.totalShares + shares
                val newCost = existing.totalCostBasis + totalAmount
                val newAvg = if (newShares > 0) newCost / newShares else 0.0
                existing.copy(
                    totalShares = newShares,
                    totalCostBasis = newCost,
                    averageBuyPrice = newAvg,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            } else {
                // SELL: reduce shares, reduce cost basis proportionally
                val newShares = maxOf(0.0, existing.totalShares - shares)
                val newCost = if (existing.totalShares > 0) {
                    existing.totalCostBasis * (newShares / existing.totalShares)
                } else 0.0
                val newAvg = if (newShares > 0) newCost / newShares else 0.0
                existing.copy(
                    totalShares = newShares,
                    totalCostBasis = newCost,
                    averageBuyPrice = newAvg,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        }

        portfolioDao.insertOrUpdateHolding(updatedHolding)
        return updatedHolding
    }

    /**
     * Converts a parsed brokerage push notification into a saved trade. If the notification only
     * included a dollar total (no share price), asks `MarketDataRepository.getCurrentPrice` for a
     * live quote to estimate the share count.
     */
    suspend fun recordBrokerageNotificationTrade(parsed: ParsedBrokerageTrade): PortfolioHolding {
        var price = parsed.pricePerShare
        var shares = parsed.shares
        if (price <= 0.0 && parsed.totalAmount > 0.0) {
            // Fall back to live market price (or $100 placeholder if completely offline) to derive shares.
            val live = marketDataRepo.getCurrentPrice(parsed.ticker) ?: 100.0
            price = live
            shares = parsed.totalAmount / price
        } else if (shares <= 0.0 && parsed.totalAmount > 0.0 && price > 0.0) {
            shares = parsed.totalAmount / price
        }
        return recordTrade(
            ticker = parsed.ticker,
            action = parsed.action,
            shares = shares,
            pricePerShare = price,
            source = TradeSource.NOTIFICATION,
            rawText = parsed.rawText,
            timestampMillis = System.currentTimeMillis()
        )
    }

    /** Deletes a single [trade] history entry (does not automatically recalculate past holdings). */
    suspend fun deleteTrade(trade: PortfolioTrade) {
        portfolioDao.deleteTrade(trade)
    }

    /** Deletes an entire [holding] position from the portfolio table. */
    suspend fun deleteHolding(holding: PortfolioHolding) {
        portfolioDao.deleteHolding(holding)
    }

    /** Directly sets/overrides the share count and average cost for [ticker] (for manual portfolio entry). */
    suspend fun setHolding(ticker: String, shares: Double, averageCost: Double): PortfolioHolding {
        val symbol = ticker.uppercase().trim()
        val totalCost = shares * averageCost
        val holding = PortfolioHolding(
            ticker = symbol,
            totalShares = shares,
            totalCostBasis = totalCost,
            averageBuyPrice = averageCost,
            lastUpdatedMillis = System.currentTimeMillis()
        )
        portfolioDao.insertOrUpdateHolding(holding)
        return holding
    }

    /** Adds [ticker] with `0.0` shares so you can track its stock price on the watchlist without owning it. */
    suspend fun addWatchlistTicker(ticker: String) {
        val symbol = ticker.uppercase().trim()
        if (symbol.isBlank()) return
        val existing = portfolioDao.getHoldingByTicker(symbol)
        if (existing == null) {
            portfolioDao.insertOrUpdateHolding(
                PortfolioHolding(
                    ticker = symbol,
                    totalShares = 0.0,
                    totalCostBasis = 0.0,
                    averageBuyPrice = 0.0,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            )
        }
    }

    /** Removes a holding or watchlist entry matching [ticker]. */
    suspend fun deleteHoldingByTicker(ticker: String) {
        portfolioDao.deleteHoldingByTicker(ticker.uppercase().trim())
    }
}
