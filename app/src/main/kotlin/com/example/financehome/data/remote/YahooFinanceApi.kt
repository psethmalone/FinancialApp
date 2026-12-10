/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: YahooFinanceApi.kt
 * ============================================================================
 * (a) What this file is:
 *     An "API menu" (using a library called Retrofit) that tells the app how
 *     to ask Yahoo Finance's web server for stock and ETF prices over the internet.
 *     Notice there is no actual networking code inside the functions—Retrofit
 *     automatically builds the real internet request from the `@GET`, `@Path`,
 *     and `@Query` tags.
 *
 * (b) How it connects to the rest of the app:
 *     The investment/portfolio and opportunity-cost features call these methods
 *     to fetch live or historical stock prices, store them locally via
 *     `MarketPriceDao` (so we don't keep hitting the internet for old dates),
 *     and read the returned `YahooFinanceResponse`.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Default query parameters like `interval: String = "1d"` or
 *       `range: String = "5d"` if you want a different default chart timeframe.
 *     - Leave alone: The `@GET("v8/finance/chart/{symbol}")` URL path, the
 *       parameter names inside `@Path` / `@Query`, and the `suspend` keyword
 *       (which ensures internet downloads run in the background without freezing
 *       the phone screen).
 * ============================================================================
 */
package com.example.financehome.data.remote

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit interface for the Yahoo Finance chart endpoint.
 *
 * Base URL: https://query1.finance.yahoo.com/
 *
 * No API key is required. The endpoint returns OHLCV (Open, High, Low, Close,
 * Volume) stock price data for a given ticker symbol over the requested time
 * range at the specified interval.
 */
interface YahooFinanceApi {

    /**
     * Fetches historical OHLCV chart data for [symbol] between two exact dates.
     * Marked `suspend` so Android runs the internet request on a background
     * thread and never freezes the user interface while waiting for Yahoo's server.
     *
     * @param symbol      The ticker symbol (e.g. "AAPL", "MSFT"). Case-insensitive on the server,
     *                    but should be normalised to uppercase by the caller.
     * @param interval    Candle interval. Common values: "1m", "5m", "1h", "1d", "1wk", "1mo".
     *                    Defaults to daily ("1d").
     * @param periodStart Unix epoch seconds – start of the requested range (inclusive).
     * @param periodEnd   Unix epoch seconds – end of the requested range (exclusive).
     * @return A [YahooFinanceResponse] wrapping the chart payload.
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getHistoricalData(
        @Path("symbol") symbol: String,
        @Query("interval") interval: String = "1d",
        @Query("period1") periodStart: Long,
        @Query("period2") periodEnd: Long,
    ): YahooFinanceResponse

    /**
     * Fetches recent chart & live price metadata for [symbol] using a relative
     * range query (for example, the last `"5d"` = 5 days).
     * Marked `suspend` for safe background network execution.
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getChart(
        @Path("symbol") symbol: String,
        @Query("range") range: String = "5d",
        @Query("interval") interval: String = "1d",
    ): YahooFinanceResponse
}
