/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     This is the "internet connection supply closet" for Dagger/Hilt. It builds the web client
 *     (OkHttp), JSON translator (Gson), API interface (Retrofit + YahooFinanceApi), and the
 *     MarketDataRepository used to fetch live stock/ETF prices (like SPY) from Yahoo Finance.
 * (b) How it connects to the rest of the app:
 *     - Installed into "SingletonComponent" with "@Singleton" on each provider so the app reuses
 *       ONE shared network client and connection pool instead of opening a new one per request.
 *     - Combines YahooFinanceApi (internet) with MarketPriceDao (from DatabaseModule.kt) inside
 *       MarketDataRepository so fetched prices get cached in phone storage for offline use.
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: TIMEOUT_SECONDS (currently 30 seconds) if you want slower or faster timeouts.
 *     - Leave alone: BASE_URL, the User-Agent header, "@Module", "@InstallIn", and "@Singleton"
 *       annotations.
 */
package com.example.financehome.di

import com.example.financehome.data.local.MarketPriceDao
import com.example.financehome.data.remote.YahooFinanceApi
import com.example.financehome.data.repository.MarketDataRepository
import com.google.gson.GsonBuilder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Hilt module that provides shared networking singletons for talking to Yahoo Finance.
 *
 * Creating OkHttpClient and Retrofit is expensive, so "@Singleton" ensures they are built
 * only once and reused for every price lookup.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private const val BASE_URL = "https://query1.finance.yahoo.com/"
    private const val TIMEOUT_SECONDS = 30L

    /**
     * Provides a logger that prints web requests/responses in debug builds only, and stays
     * silent in release builds for speed and privacy.
     */
    @Provides
    @Singleton
    fun provideLoggingInterceptor(): HttpLoggingInterceptor =
        HttpLoggingInterceptor().apply {
            // In debug mode log full request/response bodies; in release mode disable logging.
            level = if (com.example.financehome.BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

    /**
     * Provides the single shared [OkHttpClient] (the low-level HTTP messenger).
     * Adds a browser-like User-Agent header so Yahoo Finance accepts requests, attaches the
     * logger, and enforces 30-second connect/read/write timeouts so calls don't hang forever.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(
        loggingInterceptor: HttpLoggingInterceptor
    ): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                // Attach a standard User-Agent header to every outgoing request.
                val request = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 FinanceHome/1.0"
                    )
                    .build()
                chain.proceed(request)
            }
            .addInterceptor(loggingInterceptor)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

    /**
     * Provides a lenient Gson converter that turns raw JSON text from Yahoo Finance into Kotlin
     * data classes automatically.
     */
    @Provides
    @Singleton
    fun provideGsonConverterFactory(): GsonConverterFactory =
        GsonConverterFactory.create(
            GsonBuilder()
                .setLenient()
                .create()
        )

    /**
     * Provides the single shared [Retrofit] instance wired to Yahoo Finance's base URL,
     * our [OkHttpClient], and our JSON converter.
     */
    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        gsonConverterFactory: GsonConverterFactory
    ): Retrofit =
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(gsonConverterFactory)
            .build()

    /**
     * Tells Retrofit to generate the working implementation of [YahooFinanceApi].
     */
    @Provides
    @Singleton
    fun provideYahooFinanceApi(retrofit: Retrofit): YahooFinanceApi =
        retrofit.create(YahooFinanceApi::class.java)

    /**
     * Provides the single shared [MarketDataRepository] combining remote Yahoo Finance calls
     * with local database caching via [MarketPriceDao].
     */
    @Provides
    @Singleton
    fun provideMarketDataRepository(
        api: YahooFinanceApi,
        marketPriceDao: MarketPriceDao
    ): MarketDataRepository = MarketDataRepository(api, marketPriceDao)
}
