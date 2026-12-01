package com.example.financehome.data.repository

import com.example.financehome.data.local.MarketPriceDao
import com.example.financehome.data.model.MarketPrice
import com.example.financehome.data.remote.YahooChart
import com.example.financehome.data.remote.YahooFinanceApi
import com.example.financehome.data.remote.YahooFinanceResponse
import com.example.financehome.data.remote.YahooMeta
import com.example.financehome.data.remote.YahooResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MarketDataRepositoryTest {

    private class InMemoryMarketPriceDao : MarketPriceDao {
        val entries = mutableMapOf<Pair<String, Long>, MarketPrice>()

        override suspend fun insert(mp: MarketPrice) {
            entries[mp.ticker to mp.dateEpochDay] = mp
        }

        override suspend fun getPrice(ticker: String, dateEpochDay: Long): MarketPrice? =
            entries[ticker to dateEpochDay]

        override suspend fun getLatestPrice(ticker: String): MarketPrice? =
            entries.values.filter { it.ticker == ticker }.maxByOrNull { it.dateEpochDay }

        override suspend fun deleteOlderThan(thresholdMillis: Long) {
            entries.entries.removeIf { it.value.fetchedAtMillis < thresholdMillis }
        }
    }

    @Test
    fun getCurrentPrice_forceRefresh_bypassesStaleTodayCacheAndUpdatesDb() = runBlocking {
        val dao = InMemoryMarketPriceDao()
        val todayEpoch = LocalDate.now(ZoneOffset.UTC).toEpochDay()
        dao.insert(MarketPrice("SCHD", todayEpoch, 86.10, System.currentTimeMillis()))

        val api = object : YahooFinanceApi {
            override suspend fun getHistoricalData(symbol: String, interval: String, periodStart: Long, periodEnd: Long) =
                throw UnsupportedOperationException()

            override suspend fun getChart(symbol: String, range: String, interval: String) =
                YahooFinanceResponse(
                    YahooChart(
                        result = listOf(YahooResult(meta = YahooMeta(regularMarketPrice = 35.44), timestamp = null, indicators = null)),
                        error = null
                    )
                )
        }

        val repo = MarketDataRepository(api, dao)

        // Default call returns cached today entry
        assertEquals(86.10, repo.getCurrentPrice("SCHD", forceRefresh = false)!!, 0.001)

        // Forced refresh fetches live price and updates DB cache
        assertEquals(35.44, repo.getCurrentPrice("SCHD", forceRefresh = true)!!, 0.001)
        assertEquals(35.44, dao.getPrice("SCHD", todayEpoch)!!.closePrice, 0.001)
    }

    @Test
    fun getCurrentPrice_doesNotPoisonCacheWithFallbackWhenNetworkReturnsNull() = runBlocking {
        val dao = InMemoryMarketPriceDao()
        val todayEpoch = LocalDate.now(ZoneOffset.UTC).toEpochDay()

        val emptyApi = object : YahooFinanceApi {
            override suspend fun getHistoricalData(symbol: String, interval: String, periodStart: Long, periodEnd: Long) =
                throw UnsupportedOperationException()

            override suspend fun getChart(symbol: String, range: String, interval: String) =
                YahooFinanceResponse(YahooChart(result = null, error = null))
        }

        val repo = MarketDataRepository(emptyApi, dao)
        val price = repo.getCurrentPrice("SPY", forceRefresh = true)

        assertEquals(MarketDataRepository.FALLBACK_PRICES["SPY"]!!, price!!, 0.001)
        assertNull("Fallback price must not be written into market_prices cache", dao.getPrice("SPY", todayEpoch))
    }
}
