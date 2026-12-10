/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: PortfolioEntities.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprints (`@Entity`) for tracking your stock/ETF
 *     investments:
 *     1. `PortfolioHolding`: Your current total position in each stock
 *        (like "I currently own 12.5 shares of VOO").
 *     2. `PortfolioTrade`: The history log of every individual buy or sell
 *        order (like "Bought 2 shares of VOO at $480 on May 3").
 *
 * (b) How it connects to the rest of the app:
 *     - `PortfolioDao` saves and reads both tables.
 *     - Brokerage notification parsers and the Portfolio UI create
 *       `PortfolioTrade` rows and update `PortfolioHolding` totals, then pair
 *       them with prices from `MarketPrice` / `YahooFinanceApi` to show
 *       unrealized profit & loss.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName`, `TradeAction` / `TradeSource` enum names
 *       (stored as text by `Converters.kt`), and column names/types.
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Whether an investment trade added shares (`BUY`) or sold shares (`SELL`).
 * Stored as text in SQLite via [Converters].
 */
enum class TradeAction {
    BUY,
    SELL
}

/**
 * Where the trade record came from: captured automatically from a phone
 * `NOTIFICATION` (e.g., Robinhood/Fidelity) or entered `MANUAL`ly by the user.
 */
enum class TradeSource {
    NOTIFICATION,
    MANUAL
}

/**
 * Database table (`portfolio_holdings`) storing the user's current aggregated
 * position for a single stock or ETF ticker.
 *
 * Fields:
 * - [ticker]: Stock symbol (e.g., `"VOO"`, `"AAPL"`) used as the unique `@PrimaryKey`.
 * - [totalShares]: Total number of shares currently owned.
 * - [totalCostBasis]: Total dollars originally invested in those remaining shares.
 * - [averageBuyPrice]: Average price paid per share (`totalCostBasis / totalShares`).
 * - [lastUpdatedMillis]: Clock timestamp when this holding summary was last recalculated; defaults to current time.
 */
@Entity(tableName = "portfolio_holdings")
data class PortfolioHolding(
    @PrimaryKey val ticker: String,
    val totalShares: Double,
    val totalCostBasis: Double,
    val averageBuyPrice: Double,
    val lastUpdatedMillis: Long = System.currentTimeMillis()
)

/**
 * Database table (`portfolio_trades`) logging every individual buy or sell order.
 *
 * Fields:
 * - [id]: Unique trade ID (`@PrimaryKey`).
 * - [ticker]: Stock/ETF symbol traded.
 * - [action]: [TradeAction.BUY] or [TradeAction.SELL].
 * - [shares]: Number of shares bought or sold.
 * - [pricePerShare]: Execution price for one share in dollars.
 * - [totalAmount]: Total dollar value of the trade (`shares * pricePerShare`).
 * - [timestampMillis]: Clock time when the trade occurred.
 * - [source]: Whether captured from a notification or entered manually; defaults to `TradeSource.MANUAL`.
 * - [rawNotificationText]: Original brokerage notification text (useful for debugging); defaults to `null`.
 * - [notes]: Optional user note; defaults to `null`.
 */
@Entity(tableName = "portfolio_trades")
data class PortfolioTrade(
    @PrimaryKey val id: String,
    val ticker: String,
    val action: TradeAction,
    val shares: Double,
    val pricePerShare: Double,
    val totalAmount: Double,
    val timestampMillis: Long,
    val source: TradeSource = TradeSource.MANUAL,
    val rawNotificationText: String? = null,
    val notes: String? = null
)
