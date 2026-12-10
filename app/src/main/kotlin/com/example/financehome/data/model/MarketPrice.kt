/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: MarketPrice.kt
 * ============================================================================
 * (a) What this file is:
 *     The database table blueprint (`@Entity`) for caching daily stock and
 *     ETF closing prices on the phone so the app doesn't have to download
 *     the same historical price from Yahoo Finance over and over.
 *
 * (b) How it connects to the rest of the app:
 *     - `YahooFinanceApi` downloads historical stock prices from the internet.
 *     - `MarketPriceDao` saves those prices into the `market_prices` table and
 *       looks them up locally when calculating portfolio value or opportunity cost.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `tableName`, `primaryKeys`, and column names/types (they
 *       must match the SQLite table created by `AppDatabase`).
 * ============================================================================
 */
package com.example.financehome.data.model

import androidx.room.Entity

/**
 * Cached historical market close price for a given ticker and calendar day,
 * stored in the `market_prices` database table (`@Entity`).
 *
 * Uses a composite primary key of ([ticker], [dateEpochDay]) so there is
 * exactly one cached price per ticker per day.
 *
 * [dateEpochDay] is obtained via [java.time.LocalDate.toEpochDay] — the number
 * of days since the Unix epoch (1970-01-01).
 *
 * [fetchedAtMillis] records when this row was inserted, allowing the app to
 * expire stale cache entries via [MarketPriceDao.deleteOlderThan].
 *
 * Fields:
 * - [ticker]: Stock/ETF symbol (e.g., `"VOO"`, `"AAPL"`).
 * - [dateEpochDay]: Calendar date expressed as days since Jan 1, 1970.
 * - [closePrice]: Closing share price on that day in dollars.
 * - [fetchedAtMillis]: Clock timestamp when this price was downloaded and saved.
 */
@Entity(
    tableName = "market_prices",
    primaryKeys = ["ticker", "dateEpochDay"]
)
data class MarketPrice(
    val ticker: String,
    val dateEpochDay: Long,
    val closePrice: Double,
    val fetchedAtMillis: Long
)
