/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: YahooFinanceResponse.kt
 * ============================================================================
 * (a) What this file is:
 *     A nested set of data containers ("data classes") that mirror the exact
 *     JSON structure returned by Yahoo Finance's web API. Think of it like a
 *     Russian nesting doll: `YahooFinanceResponse` -> `YahooChart` ->
 *     `YahooResult` -> `YahooMeta` & `YahooIndicators` -> `YahooQuote`.
 *
 * (b) How it connects to the rest of the app:
 *     `YahooFinanceApi` asks the internet for stock data and receives raw text
 *     in JSON format. Gson automatically translates that JSON into these classes
 *     so the portfolio and market-price calculators can read closing prices,
 *     live market prices, and any error messages safely.
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: All `@SerializedName("...")` annotations, property names,
 *       and `?` (nullable) types—Yahoo sometimes omits fields or returns `null`
 *       on market holidays, so making them non-null or renaming keys would
 *       crash the app when parsing stock prices.
 * ============================================================================
 */
package com.example.financehome.data.remote

import com.google.gson.annotations.SerializedName

// ---------------------------------------------------------------------------
// Top-level response wrapper
// ---------------------------------------------------------------------------

/**
 * Root object returned by the Yahoo Finance chart endpoint.
 *
 * JSON shape:
 * ```json
 * { "chart": { "result": [...], "error": null } }
 * ```
 */
data class YahooFinanceResponse(
    // Holds the main "chart" section of Yahoo's response.
    @SerializedName("chart")
    val chart: YahooChart,
)

// ---------------------------------------------------------------------------
// chart
// ---------------------------------------------------------------------------

/**
 * Container for the chart payload.
 *
 * [result] is `null` when the ticker is unrecognised or the request fails
 * at the Yahoo side, in which case [error] will be non-null.
 */
data class YahooChart(
    /** One entry per requested symbol. Typically a single-element list. */
    @SerializedName("result")
    val result: List<YahooResult>?,

    /** Non-null when Yahoo Finance returns an application-level error. */
    @SerializedName("error")
    val error: YahooError?,
)

// ---------------------------------------------------------------------------
// chart.result[n]
// ---------------------------------------------------------------------------

/**
 * Per-symbol result object.
 *
 * [timestamp] is a parallel array to the quote arrays inside [indicators].
 * Index `i` in [timestamp] corresponds to index `i` in every quote array.
 */
data class YahooResult(
    // Summary metadata such as the current live price and ticker symbol. Defaults to null if missing.
    @SerializedName("meta")
    val meta: YahooMeta? = null,

    /**
     * Unix epoch seconds for each candle's open time.
     * May be `null` if Yahoo returns no data for the requested range.
     */
    @SerializedName("timestamp")
    val timestamp: List<Long>?,

    // Holds the lists of daily/hourly stock prices (open, high, low, close, volume).
    @SerializedName("indicators")
    val indicators: YahooIndicators?,
)

/**
 * Summary metadata about the stock symbol returned by Yahoo Finance.
 *
 * Fields:
 * - [regularMarketPrice]: Most recent live or closing market price; defaults to `null`.
 * - [chartPreviousClose]: Closing price from before the chart's requested start; defaults to `null`.
 * - [previousClose]: Prior trading day's closing price; defaults to `null`.
 * - [symbol]: Ticker symbol confirmed by Yahoo (e.g., `"AAPL"`); defaults to `null`.
 */
data class YahooMeta(
    @SerializedName("regularMarketPrice")
    val regularMarketPrice: Double? = null,

    @SerializedName("chartPreviousClose")
    val chartPreviousClose: Double? = null,

    @SerializedName("previousClose")
    val previousClose: Double? = null,

    @SerializedName("symbol")
    val symbol: String? = null
)

// ---------------------------------------------------------------------------
// chart.result[n].indicators
// ---------------------------------------------------------------------------

/**
 * Wrapper that holds the OHLCV quote arrays.
 *
 * Yahoo Finance also returns an `adjclose` list inside this object, but it is
 * not modelled here because we only need closing prices for P&L calculations.
 */
data class YahooIndicators(
    /** Typically a single-element list containing OHLCV arrays. */
    @SerializedName("quote")
    val quote: List<YahooQuote>?,
)

// ---------------------------------------------------------------------------
// chart.result[n].indicators.quote[n]
// ---------------------------------------------------------------------------

/**
 * Per-candle OHLCV data.
 *
 * Individual list elements can be `null` for sessions where trading was
 * halted or data is otherwise unavailable (e.g. a holiday in the middle of
 * a weekly range). Callers should guard against `null` entries.
 */
data class YahooQuote(
    /** Closing price for each candle, parallel to [YahooResult.timestamp]. */
    @SerializedName("close")
    val close: List<Double?>?,

    /** Opening price for each candle. */
    @SerializedName("open")
    val open: List<Double?>?,

    /** Intraday high for each candle. */
    @SerializedName("high")
    val high: List<Double?>?,

    /** Intraday low for each candle. */
    @SerializedName("low")
    val low: List<Double?>?,

    /** Volume (number of shares traded) for each candle. */
    @SerializedName("volume")
    val volume: List<Long?>?,
)

// ---------------------------------------------------------------------------
// Error object (returned when Yahoo reports an application-level problem)
// ---------------------------------------------------------------------------

/**
 * Application-level error returned by Yahoo Finance when a ticker is invalid
 * or data is unavailable.
 *
 * Example:
 * ```json
 * { "code": "Not Found", "description": "No fundamentals data found for any of the summaryTypes=..." }
 * ```
 */
data class YahooError(
    // Short error label (e.g., "Not Found").
    @SerializedName("code")
    val code: String?,

    // Detailed human-readable explanation from Yahoo's server.
    @SerializedName("description")
    val description: String?,
)
