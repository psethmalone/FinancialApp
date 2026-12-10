/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: PortfolioDao.kt
 * ============================================================================
 * (a) What this file is:
 *     The database librarian (`@Dao`) for the investment portfolio tables:
 *     `portfolio_holdings` (current shares owned per ticker) and
 *     `portfolio_trades` (individual buy/sell trade history).
 *
 *     DAO basics:
 *     - `Flow<...>`: Live streams that keep the Portfolio screen up to date
 *       whenever a new trade is logged or parsed from a brokerage notification.
 *     - `suspend`: Background one-time lookups, inserts, and deletes that won't
 *       freeze the screen.
 *
 * (b) How it connects to the rest of the app:
 *     Provided by `AppDatabase.portfolioDao()` and used by the Portfolio
 *     screen, brokerage notification parser, and backup/restore utilities.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: SQL queries and method signatures.
 * ============================================================================
 */
package com.example.financehome.data.local

import androidx.room.*
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.PortfolioTrade
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (`@Dao`) for [PortfolioHolding] and [PortfolioTrade] rows.
 */
@Dao
interface PortfolioDao {

    // ── Holdings ─────────────────────────────────────────────────────────────

    /** Live stream (`Flow`) of all current stock/ETF holdings sorted alphabetically by ticker. */
    @Query("SELECT * FROM portfolio_holdings ORDER BY ticker ASC")
    fun getAllHoldings(): Flow<List<PortfolioHolding>>

    /** One-shot (`suspend`) lookup for a single holding by [ticker]; `null` if not owned. */
    @Query("SELECT * FROM portfolio_holdings WHERE ticker = :ticker LIMIT 1")
    suspend fun getHoldingByTicker(ticker: String): PortfolioHolding?

    /** Inserts a new [holding] or overwrites an existing one with the same `ticker`. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateHolding(holding: PortfolioHolding)

    /** Batch-inserts or overwrites a list of [holdings] (e.g., during backup restore). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHoldings(holdings: List<PortfolioHolding>)

    /** Deletes the given [holding] row from `portfolio_holdings`. */
    @Delete
    suspend fun deleteHolding(holding: PortfolioHolding)

    /** Deletes a holding directly by its [ticker] symbol (e.g., when all shares are sold). */
    @Query("DELETE FROM portfolio_holdings WHERE ticker = :ticker")
    suspend fun deleteHoldingByTicker(ticker: String)

    // ── Trades ───────────────────────────────────────────────────────────────

    /** Live stream (`Flow`) of every logged buy/sell trade, newest first. */
    @Query("SELECT * FROM portfolio_trades ORDER BY timestampMillis DESC")
    fun getAllTrades(): Flow<List<PortfolioTrade>>

    /** Live stream (`Flow`) of all buy/sell trades filtered to a single [ticker], newest first. */
    @Query("SELECT * FROM portfolio_trades WHERE ticker = :ticker ORDER BY timestampMillis DESC")
    fun getTradesForTicker(ticker: String): Flow<List<PortfolioTrade>>

    /** Saves one [trade], overwriting if a trade with the same `id` already exists. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrade(trade: PortfolioTrade)

    /** Batch-saves a list of [trades] in the background. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrades(trades: List<PortfolioTrade>)

    /** Permanently deletes the given [trade] row. */
    @Delete
    suspend fun deleteTrade(trade: PortfolioTrade)
}
